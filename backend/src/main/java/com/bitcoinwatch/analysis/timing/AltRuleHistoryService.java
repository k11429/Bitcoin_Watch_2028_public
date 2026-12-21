package com.bitcoinwatch.analysis.timing;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.CandleData;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** Membership is checked before this bounded shared cache is requested. No subscriptions or BTC-history writes. */
@Service
public class AltRuleHistoryService {
    static final List<CandleTimeframe> FRAMES = List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1);
    private final WatchlistDailyClient candles;
    private final WatchlistMarketClient markets;
    private final MarketDataProperties settings;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, Slot> slots = new LinkedHashMap<>(128, .75f, true);
    private final ExecutorService worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), r -> {
        var thread = new Thread(r, "watchlist-rule-history"); thread.setDaemon(true); return thread;
    });
    public AltRuleHistoryService(WatchlistDailyClient candles, WatchlistMarketClient markets, MarketDataProperties settings,
            JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) {
        this.candles = candles; this.markets = markets; this.settings = settings; this.jdbc = jdbc;
        this.json = json; this.clock = marketDataClock;
    }
    public record Snapshot(String marketKey, boolean listed, boolean caution, Instant fetchedAt, Instant listingCheckedAt,
            Map<String, List<CandleData>> candles) { }
    public record Source(String status, boolean refreshing, Instant fetchedAt, Instant retryAt, Map<String, Integer> candleCounts) { }
    public record View(Source source, Map<String, List<CandleData>> candles) { }
    private static final class Slot {
        Snapshot snapshot;
        boolean pending;
        String error;
        Instant next = Instant.MIN;
    }

    public View view(WatchlistCatalog.Market market) {
        var slot = request(market);
        synchronized (slot) {
            Instant at = clock.instant();
            var saved = slot.snapshot;
            String status = !settings.enabled() ? "DISABLED" : slot.error != null ? slot.error : saved == null ? "LOADING"
                    : !saved.listed() ? "NOT_LISTED" : saved.caution() ? "CAUTION"
                    : saved.fetchedAt().isAfter(at) || !saved.fetchedAt().plusSeconds(600).isAfter(at)
                        || saved.listingCheckedAt().isAfter(at) || !saved.listingCheckedAt().plusSeconds(1800).isAfter(at) ? "STALE" : "READY";
            var counts = new LinkedHashMap<String, Integer>();
            FRAMES.forEach(tf -> counts.put(tf.code(), saved == null ? 0 : saved.candles().get(tf.code()).size()));
            // Preserve the cached snapshot for recovery, but never present stale/error/caution data as a current score.
            return new View(new Source(status, slot.pending, saved == null ? null : saved.fetchedAt(),
                    slot.next.equals(Instant.MIN) ? at : slot.next, Map.copyOf(counts)),
                    status.equals("READY") ? saved.candles() : Map.of());
        }
    }

    private synchronized Slot request(WatchlistCatalog.Market market) {
        if (!slots.containsKey(market.key()) && slots.size() >= 128) {
            var idle = slots.entrySet().stream().filter(e -> { synchronized (e.getValue()) { return !e.getValue().pending; } }).findFirst();
            if (idle.isPresent()) slots.remove(idle.get().getKey());
            else { var busy = new Slot(); busy.error = "BUSY"; busy.next = clock.instant().plusSeconds(60); return busy; }
        }
        Slot slot = slots.computeIfAbsent(market.key(), key -> {
            var created = new Slot();
            try {
                var payloads = jdbc.queryForList("SELECT payload_json FROM watchlist_market_cache WHERE market_key=?", String.class, "RULES:" + key);
                if (!payloads.isEmpty()) {
                    var saved = json.readValue(payloads.getFirst(), Snapshot.class);
                    if (valid(saved, market)) created.snapshot = saved;
                    else created.error = "SOURCE_UNAVAILABLE";
                }
            } catch (RuntimeException unavailable) { created.error = "SOURCE_UNAVAILABLE"; }
            return created;
        });
        synchronized (slot) {
            Instant at = clock.instant();
            var saved = slot.snapshot;
            boolean due = saved == null || slot.error != null || saved.fetchedAt().isAfter(at)
                    || !saved.fetchedAt().plusSeconds(300).isAfter(at) || saved.listingCheckedAt().isAfter(at)
                    || !saved.listingCheckedAt().plusSeconds(1800).isAfter(at);
            if (saved != null && saved.listed() && !saved.caution()) {
                for (var tf : FRAMES) {
                    var bars = saved.candles().get(tf.code());
                    Instant expected = tf.floorOpenTime(at.minusSeconds(tf == CandleTimeframe.HOUR_4 ? 180 : 1800));
                    if (bars.isEmpty() || bars.getLast().closeTime().isBefore(expected)) due = true;
                }
            }
            if (settings.enabled() && due && !slot.pending && !at.isBefore(slot.next)) {
                slot.pending = true;
                try { worker.execute(() -> refresh(market, slot)); }
                catch (RejectedExecutionException busy) { slot.pending = false; slot.error = "BUSY"; slot.next = at.plusSeconds(60); }
            }
        }
        return slot;
    }

    private boolean valid(Snapshot saved, WatchlistCatalog.Market market) {
        if (saved == null || !market.key().equals(saved.marketKey()) || saved.fetchedAt() == null || saved.listingCheckedAt() == null
                || saved.candles() == null || saved.candles().size() != FRAMES.size()) return false;
        for (var tf : FRAMES) {
            var bars = saved.candles().get(tf.code());
            if (bars == null || bars.size() > 250 || bars.stream().anyMatch(c -> c == null || c.provider() != market.provider()
                    || !market.symbol().equals(c.symbol()) || c.timeframe() != tf || c.openTime() == null || c.closeTime() == null
                    || c.receivedAt() == null || c.openPrice() == null || c.highPrice() == null || c.lowPrice() == null
                    || c.closePrice() == null || c.baseVolume() == null || !c.closed())) return false;
        }
        return true;
    }

    private void refresh(WatchlistCatalog.Market market, Slot slot) {
        try {
            var listing = markets.listings(market.provider());
            Instant started = clock.instant();
            if (listing.checkedAt() == null || listing.checkedAt().isAfter(started)
                    || !listing.checkedAt().plusSeconds(1800).isAfter(started)) throw new IllegalStateException("Listing is not current");
            boolean listed = listing.symbols().contains(market.symbol()), caution = listing.cautions().contains(market.symbol());
            var series = new LinkedHashMap<String, List<CandleData>>();
            for (var tf : FRAMES) series.put(tf.code(), listed && !caution ? candles.ruleBars(market.provider(), market.symbol(), tf, started) : List.of());
            var snapshot = new Snapshot(market.key(), listed, caution, started, listing.checkedAt(), Map.copyOf(series));
            if (!valid(snapshot, market)) throw new IllegalStateException("Invalid rule candle snapshot");
            String key = "RULES:" + market.key(), payload = json.writeValueAsString(snapshot);
            var storedAt = Timestamp.from(clock.instant());
            if (jdbc.update("UPDATE watchlist_market_cache SET payload_json=?,stored_at=? WHERE market_key=?", payload, storedAt, key) == 0)
                jdbc.update("INSERT INTO watchlist_market_cache(market_key,payload_json,stored_at) VALUES (?,?,?)", key, payload, storedAt);
            synchronized (slot) { slot.snapshot = snapshot; slot.error = null; }
        } catch (Exception unavailable) {
            synchronized (slot) { slot.error = "SOURCE_UNAVAILABLE"; }
            if (unavailable instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally { synchronized (slot) { slot.next = clock.instant().plusSeconds(60); slot.pending = false; } }
    }
    @PreDestroy void close() { worker.shutdownNow(); }
}
