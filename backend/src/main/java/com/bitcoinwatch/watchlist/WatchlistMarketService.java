package com.bitcoinwatch.watchlist;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** On-demand public cache, shared across users. No unbounded job queue or per-user market subscriptions. */
@Service
public class WatchlistMarketService {
    private final WatchlistMarketClient client;
    private final WatchlistDailyClient daily;
    private final MarketDataProperties settings;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, Slot> slots = new LinkedHashMap<>(128, .75f, true);
    private final ExecutorService worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), r -> {
        var t = new Thread(r, "watchlist-public-data"); t.setDaemon(true); return t;
    });
    public WatchlistMarketService(WatchlistMarketClient client, WatchlistDailyClient daily, MarketDataProperties settings,
            JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) {
        this.client = client; this.daily = daily; this.settings = settings; this.jdbc = jdbc; this.json = json; this.clock = marketDataClock;
    }
    public record Snapshot(String marketKey, boolean listed, Instant listingCheckedAt, WatchlistMarketClient.Quote quote,
            List<RelativePerformance.Close> closes, Instant historyFetchedAt) { }
    public record View(WatchlistCatalog.Market market, String status, boolean refreshing, Instant retryAt,
            Instant listingCheckedAt, WatchlistMarketClient.Quote quote, Instant historyFetchedAt,
            RelativePerformance.Comparison sevenDays, RelativePerformance.Comparison thirtyDays) { }
    private static final class Slot {
        volatile Snapshot snapshot;
        volatile boolean pending;
        volatile String error;
        volatile Instant next = Instant.MIN;
    }

    public View view(WatchlistCatalog.Market market) {
        // Always schedule the same-venue BTC benchmark, even when the user didn't add BTC.
        Slot benchmark = request(market.benchmark());
        Slot slot = request(market);
        Instant now = clock.instant();
        Snapshot snap = slot.snapshot, btc = benchmark.snapshot;
        String status = !settings.enabled() ? "DISABLED" : slot.error != null ? "SOURCE_UNAVAILABLE"
                : snap == null ? "LOADING" : !snap.listed() ? "NOT_LISTED"
                : usable(snap, now) ? "READY" : "STALE";
        boolean compare = status.equals("READY") && benchmark.error == null && btc != null && btc.listed() && usable(btc, now);
        return new View(market, status, slot.pending || benchmark.pending, slot.next.equals(Instant.MIN) ? now : slot.next, snap == null ? null : snap.listingCheckedAt(),
                snap == null ? null : snap.quote(), snap == null ? null : snap.historyFetchedAt(),
                comparison(snap, btc, compare, 7, now), comparison(snap, btc, compare, 30, now));
    }
    private RelativePerformance.Comparison comparison(Snapshot a, Snapshot b, boolean ready, int days, Instant at) {
        return ready ? RelativePerformance.calculate(a.closes(), b.closes(), days, at)
                : RelativePerformance.missing(days, null, null, "WAITING_FOR_SOURCE");
    }
    private boolean usable(Snapshot snapshot, Instant at) {
        var q = snapshot.quote();
        return snapshot.listingCheckedAt() != null && !snapshot.listingCheckedAt().isAfter(at)
                && snapshot.listingCheckedAt().plusSeconds(1800).isAfter(at) && q != null
                && !q.receivedAt().isAfter(at) && !q.eventAt().isAfter(at.plusSeconds(5))
                && q.receivedAt().plusSeconds(120).isAfter(at) && q.eventAt().plusSeconds(120).isAfter(at);
    }
    private synchronized Slot request(WatchlistCatalog.Market market) {
        if (!slots.containsKey(market.key()) && slots.size() >= 128) {
            var idle = slots.entrySet().stream().filter(e -> !e.getValue().pending).findFirst();
            if (idle.isPresent()) slots.remove(idle.get().getKey());
            else { var busy = new Slot(); busy.error = "BUSY"; busy.next = clock.instant().plusSeconds(60); return busy; }
        }
        Slot slot = slots.computeIfAbsent(market.key(), key -> {
            var s = new Slot();
            try {
                var values = jdbc.queryForList("SELECT payload_json FROM watchlist_market_cache WHERE market_key=?", String.class, key);
                if (!values.isEmpty()) {
                    var saved = json.readValue(values.getFirst(), Snapshot.class);
                    if (key.equals(saved.marketKey()) && saved.closes() != null) s.snapshot = saved;
                }
            } catch (RuntimeException unavailable) { s.error = "CACHE_UNAVAILABLE"; }
            return s;
        });
        synchronized (slot) {
            if (settings.enabled() && !slot.pending && !clock.instant().isBefore(slot.next)) {
                slot.pending = true;
                try { worker.execute(() -> refresh(market, slot)); }
                catch (RejectedExecutionException busy) { slot.pending = false; slot.error = "BUSY"; slot.next = clock.instant().plusSeconds(60); }
            }
        }
        return slot;
    }
    private void refresh(WatchlistCatalog.Market market, Slot slot) {
        try {
            var listing = client.listings(market.provider());
            var before = slot.snapshot;
            boolean listed = listing.symbols().contains(market.symbol());
            var quote = listed ? client.quote(market) : null;
            Instant fetched = before == null ? null : before.historyFetchedAt();
            List<RelativePerformance.Close> closes = before == null ? List.of() : before.closes();
            Instant at = clock.instant();
            // The day's first response is fetched again after restart or UTC date boundary; no interpolated bars.
            if (listed && (fetched == null || fetched.isAfter(at) || fetched.plusSeconds(1800).isBefore(at)
                    || !fetched.truncatedTo(ChronoUnit.DAYS).equals(at.truncatedTo(ChronoUnit.DAYS)))) {
                closes = daily.fetch(market.provider(), market.symbol(), at).stream()
                        .filter(c -> c.closed() && !c.closeTime().isAfter(at))
                        .map(c -> new RelativePerformance.Close(c.openTime(), c.closePrice())).toList();
                fetched = at; // Keep the request's UTC day if the response crosses midnight.
            }
            var next = new Snapshot(market.key(), listed, listing.checkedAt(), quote, List.copyOf(closes), fetched);
            String payload = json.writeValueAsString(next);
            int updated = jdbc.update("UPDATE watchlist_market_cache SET payload_json=?,stored_at=? WHERE market_key=?",
                    payload, Timestamp.from(clock.instant()), market.key());
            if (updated == 0) jdbc.update("INSERT INTO watchlist_market_cache(market_key,payload_json,stored_at) VALUES (?,?,?)",
                    market.key(), payload, Timestamp.from(clock.instant()));
            slot.snapshot = next; slot.error = null;
        } catch (Exception failed) {
            slot.error = "SOURCE_UNAVAILABLE";
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            synchronized (slot) { slot.next = clock.instant().plusSeconds(60); slot.pending = false; }
        }
    }
    @PreDestroy void close() { worker.shutdownNow(); }
}
