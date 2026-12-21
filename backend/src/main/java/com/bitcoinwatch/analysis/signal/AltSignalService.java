package com.bitcoinwatch.analysis.signal;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.regime.CompositeRegimeService;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import com.bitcoinwatch.watchlist.WatchlistMarketService;
import jakarta.annotation.PreDestroy;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** Bounded, shared on-demand cache; membership is checked before calling this service. */
@Service
public class AltSignalService {
    private final WatchlistDailyClient candles;
    private final WatchlistMarketClient client;
    private final WatchlistMarketService markets;
    private final CompositeRegimeService regimes;
    private final SignalEngine engine;
    private final AltSignalPolicy policy;
    private final MarketDataProperties settings;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    private final Map<String, Slot> slots = new LinkedHashMap<>(128, .75f, true);
    private final ExecutorService worker = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(64), r -> {
        var thread = new Thread(r, "watchlist-signal-history"); thread.setDaemon(true); return thread;
    });
    public AltSignalService(WatchlistDailyClient candles, WatchlistMarketClient client, WatchlistMarketService markets,
            CompositeRegimeService regimes, SignalEngine engine, AltSignalPolicy policy, MarketDataProperties settings,
            JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) {
        this.candles = candles; this.client = client; this.markets = markets; this.regimes = regimes; this.engine = engine;
        this.policy = policy; this.settings = settings; this.jdbc = jdbc; this.json = json; this.clock = marketDataClock;
    }
    public record Snapshot(String marketKey, boolean listed, boolean caution, Instant fetchedAt, List<SignalEngine.Bar> bars) { }
    public record View(WatchlistCatalog.Market market, String status, boolean refreshing, Instant fetchedAt,
            Instant retryAt, int candleCount, SignalEngine.Result result) { }
    private static class Slot {
        volatile Snapshot snapshot;
        volatile boolean pending;
        volatile String error;
        volatile Instant next = Instant.MIN;
    }
    public void prepare(WatchlistCatalog.Market market) { request(market); }
    public View view(WatchlistCatalog.Market market) {
        var slot = request(market);
        Snapshot saved;
        String failure;
        boolean pending;
        Instant next;
        synchronized (slot) { saved = slot.snapshot; failure = slot.error; pending = slot.pending; next = slot.next; }
        Instant at = clock.instant();
        String status = !settings.enabled() ? "DISABLED" : failure != null ? failure : saved == null ? "LOADING"
                : !saved.listed() ? "NOT_LISTED" : saved.fetchedAt().isAfter(at) || saved.fetchedAt().plusSeconds(600).isBefore(at) ? "STALE" : "READY";
        var bars = saved == null ? List.<SignalEngine.Bar>of() : saved.bars();
        var source = markets.view(market);
        var benchmark = markets.view(market.benchmark());
        // Capture asOf after reading the cache so receipt time never accidentally becomes future input.
        var base = engine.evaluate(bars, regimes.context(), market.key());
        var result = policy.apply(base, market, bars, source, benchmark, status, saved != null && saved.caution());
        return new View(market, status, pending || source.refreshing(), saved == null ? null : saved.fetchedAt(),
                next.equals(Instant.MIN) ? at : next, bars.size(), result);
    }
    private synchronized Slot request(WatchlistCatalog.Market market) {
        if (!slots.containsKey(market.key()) && slots.size() >= 128) {
            var idle = slots.entrySet().stream().filter(e -> !e.getValue().pending).findFirst();
            if (idle.isPresent()) slots.remove(idle.get().getKey());
            else { var busy = new Slot(); busy.error = "BUSY"; busy.next = clock.instant().plusSeconds(60); return busy; }
        }
        var slot = slots.computeIfAbsent(market.key(), key -> {
            var created = new Slot();
            try {
                var saved = jdbc.queryForList("SELECT payload_json FROM watchlist_market_cache WHERE market_key=?", String.class, "SIGNAL:" + key);
                if (!saved.isEmpty()) {
                    var snapshot = json.readValue(saved.getFirst(), Snapshot.class);
                    if (key.equals(snapshot.marketKey()) && snapshot.bars() != null && snapshot.bars().size() <= 200 && snapshot.fetchedAt() != null) created.snapshot = snapshot;
                }
            } catch (RuntimeException invalid) { created.error = "SOURCE_UNAVAILABLE"; }
            return created;
        });
        synchronized (slot) {
            Instant at = clock.instant();
            var snapshot = slot.snapshot;
            Instant expected = CandleTimeframe.HOUR_4.floorOpenTime(at.minusSeconds(180));
            boolean due = snapshot == null || slot.error != null || snapshot.fetchedAt().isAfter(at) || !snapshot.fetchedAt().plusSeconds(300).isAfter(at)
                    || (snapshot.listed() && (snapshot.bars().isEmpty() || snapshot.bars().getLast().closeTime().isBefore(expected)));
            if (settings.enabled() && due && !slot.pending && !at.isBefore(slot.next)) {
                slot.pending = true;
                try { worker.execute(() -> refresh(market, slot)); }
                catch (RejectedExecutionException busy) { slot.pending = false; slot.error = "BUSY"; slot.next = at.plusSeconds(60); }
            }
        }
        return slot;
    }
    private void refresh(WatchlistCatalog.Market market, Slot slot) {
        try {
            var listing = client.listings(market.provider());
            boolean listed = listing.symbols().contains(market.symbol());
            Instant started = clock.instant();
            var bars = listed ? candles.signalBars(market.provider(), market.symbol(), started).stream()
                    .map(c -> new SignalEngine.Bar(new PriceBar(c.openTime(), c.openPrice(), c.highPrice(), c.lowPrice(), c.closePrice(), c.baseVolume()),
                            c.closeTime(), c.receivedAt(), c.closed()))
                    .sorted(java.util.Comparator.comparing(b -> b.prices().openTime())).toList() : List.<SignalEngine.Bar>of();
            var snapshot = new Snapshot(market.key(), listed, listing.cautions().contains(market.symbol()), started, bars);
            String payload = json.writeValueAsString(snapshot), key = "SIGNAL:" + market.key();
            var storedAt = Timestamp.from(clock.instant());
            if (jdbc.update("UPDATE watchlist_market_cache SET payload_json=?,stored_at=? WHERE market_key=?", payload, storedAt, key) == 0)
                jdbc.update("INSERT INTO watchlist_market_cache(market_key,payload_json,stored_at) VALUES (?,?,?)", key, payload, storedAt);
            synchronized (slot) { slot.snapshot = snapshot; slot.error = null; }
        } catch (Exception failed) {
            synchronized (slot) { slot.error = "SOURCE_UNAVAILABLE"; }
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally { synchronized (slot) { slot.next = clock.instant().plusSeconds(60); slot.pending = false; } }
    }
    @PreDestroy void close() { worker.shutdownNow(); }
}
