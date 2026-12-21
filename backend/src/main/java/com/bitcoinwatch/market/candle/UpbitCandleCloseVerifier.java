package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/** Verify already-observed expired candles, independently of the 15-minute history scan. */
@Component
class UpbitCandleCloseVerifier implements SmartLifecycle {
    static final Duration CLOSE_GRACE = Duration.ofSeconds(3);
    static final int MAX_CANDLES = 200;
    private static final Logger log = LoggerFactory.getLogger(UpbitCandleCloseVerifier.class);
    private final MarketCandleRepository repository;
    private final UpbitCandleRestClient client;
    private final CandleIngestionService ingestion;
    private final CandleDataProperties properties;
    private final String symbol;
    private final boolean enabled;
    private final Clock clock;
    private final Supplier<ScheduledExecutorService> schedulerFactory;
    private final EnumMap<CandleTimeframe, Attempt> attempts = new EnumMap<>(CandleTimeframe.class);
    private final Object cycleLock = new Object();
    private volatile boolean running;
    private volatile long generation;
    private long lastCycleGeneration = -1;
    private ScheduledExecutorService scheduler;

    @Autowired
    UpbitCandleCloseVerifier(MarketCandleRepository repository, UpbitCandleRestClient client,
            CandleIngestionService ingestion, CandleDataProperties properties, MarketDataProperties market,
            Clock marketDataClock,
            @Value("${app.candle-data.upbit-close-verification-enabled:true}") boolean verificationEnabled) {
        this(repository, client, ingestion, properties, market, marketDataClock, verificationEnabled,
                () -> Executors.newSingleThreadScheduledExecutor(
                        Thread.ofPlatform().daemon().name("upbit-candle-close").factory()));
    }

    UpbitCandleCloseVerifier(MarketCandleRepository repository, UpbitCandleRestClient client,
            CandleIngestionService ingestion, CandleDataProperties properties, MarketDataProperties market,
            Clock marketDataClock, boolean verificationEnabled, Supplier<ScheduledExecutorService> schedulerFactory) {
        this.repository = repository; this.client = client; this.ingestion = ingestion;
        this.properties = properties; this.symbol = market.upbit().symbol(); this.clock = marketDataClock;
        this.enabled = verificationEnabled && properties.enabled() && market.enabled();
        this.schedulerFactory = schedulerFactory;
    }

    @Override public synchronized void start() {
        if (!enabled || running) return;
        running = true;
        generation++;
        scheduler = schedulerFactory.get();
        scheduler.scheduleWithFixedDelay(this::reconcile, 2, 5, TimeUnit.SECONDS);
    }

    // Package-visible for deterministic tests; the scheduler and manual test call cannot overlap.
    void reconcile() {
        synchronized (cycleLock) {
            if (!running) return;
            long epoch = generation;
            if (lastCycleGeneration != epoch) { attempts.clear(); lastCycleGeneration = epoch; }
            for (var timeframe : properties.timeframes().stream().distinct().toList()) {
                if (!active(epoch) || Thread.currentThread().isInterrupted()) return;
                Instant now = clock.instant();
                var previous = attempts.get(timeframe);
                if (previous != null && now.isBefore(previous.retryAt())) continue;
                try {
                    Instant through = now.minus(CLOSE_GRACE);
                    // Bound each indexed scan, even when an old malformed/absent bar stays unverified.
                    Instant from = timeframe.previousOpenTime(through);
                    for (int i = 1; i < MAX_CANDLES; i++) from = timeframe.previousOpenTime(from);
                    var pending = pending(timeframe, from, through);
                    if (pending.isEmpty()) { attempts.remove(timeframe); continue; }
                    Instant before = pending.getFirst().getCloseTime();
                    Instant oldest = pending.getLast().getOpenTime();
                    int count = (int) Math.min(MAX_CANDLES, Math.max(1, timeframe.intervalsBetween(oldest, before)));
                    var candles = client.fetch(symbol, timeframe, count, before);
                    validate(candles, timeframe, before, through);
                    if (!active(epoch) || Thread.currentThread().isInterrupted()) return;
                    ingestion.upsertAll(candles);
                    if (!active(epoch)) return;
                    var remaining = pending(timeframe, from, through);
                    if (!remaining.isEmpty()) throw new IOException("REST did not confirm all pending candles");
                    attempts.remove(timeframe);
                    log.info("Upbit candle close verified: symbol={}, timeframe={}, requested={}, received={}, through={}",
                            symbol, timeframe.code(), pending.size(), candles.size(), before);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (IOException | RuntimeException failure) {
                    if (!active(epoch)) return;
                    int failures = previous == null ? 1 : Math.min(5, previous.failures() + 1);
                    Instant retryAt = clock.instant().plusSeconds(Math.min(60, 5L << (failures - 1)));
                    if (failure instanceof UpbitCandleRestClient.RateLimitedException limited
                            && limited.retryAt.isAfter(retryAt)) retryAt = limited.retryAt;
                    attempts.put(timeframe, new Attempt(failures, retryAt));
                    // Do not log upstream bodies, URLs, credentials, or raw exception messages.
                    log.warn("Upbit candle close pending: symbol={}, timeframe={}, category={}, retryAt={}",
                            symbol, timeframe.code(), failure.getClass().getSimpleName(), retryAt);
                }
            }
        }
    }

    private List<MarketCandle> pending(CandleTimeframe timeframe, Instant from, Instant through) {
        return repository.findPendingCloseVerification(MarketDataProviderId.UPBIT, symbol, timeframe,
                from, through, CandleSource.WEBSOCKET, PageRequest.of(0, MAX_CANDLES));
    }

    private void validate(List<CandleData> candles, CandleTimeframe timeframe, Instant before, Instant through)
            throws IOException {
        var identities = new HashSet<Instant>();
        for (var candle : candles) {
            if (candle.provider() != MarketDataProviderId.UPBIT || !candle.symbol().equals(symbol)
                    || candle.timeframe() != timeframe || candle.source() != CandleSource.REST || !candle.closed()
                    || !candle.openTime().isBefore(before) || candle.closeTime().isAfter(before)
                    || candle.closeTime().isAfter(through) || candle.receivedAt().isAfter(clock.instant())
                    || candle.eventTime().isAfter(candle.receivedAt()) || candle.eventTime().isBefore(candle.openTime())
                    || !identities.add(candle.openTime()))
                throw new IOException("Invalid close verification response");
        }
        // Empty / no-trade responses never manufacture candles. Remaining DB rows cause a retry.
    }

    @Override public synchronized void stop() {
        running = false;
        generation++;
        if (scheduler != null) scheduler.shutdownNow();
    }
    @Override public boolean isRunning() { return running; }
    private boolean active(long epoch) { return running && epoch == generation; }
    @Override public int getPhase() { return Integer.MAX_VALUE - 190; }
    private record Attempt(int failures, Instant retryAt) { }
}
