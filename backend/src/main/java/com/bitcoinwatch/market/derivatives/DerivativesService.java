package com.bitcoinwatch.market.derivatives;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.derivatives.DerivativesEngine.Observation;
import com.bitcoinwatch.market.history.HistoryRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

@Service
@EnableConfigurationProperties(DerivativesProperties.class)
public class DerivativesService implements SmartLifecycle {
    private static final Logger log = LoggerFactory.getLogger(DerivativesService.class);
    private final DerivativesClient client;
    private final DerivativesEngine engine;
    private final DerivativesProperties properties;
    private final Clock clock;
    private final HistoryRecorder history;
    private final FundingHistoryRecovery fundingRecovery;
    private final boolean marketEnabled;
    private final Map<String, Observation> observations = new ConcurrentHashMap<>();
    private volatile boolean running;
    private ScheduledExecutorService scheduler;
    private final Map<String, ExecutorService> fundingWorkers = new ConcurrentHashMap<>();
    private final Map<String, AtomicBoolean> fundingInFlight = new ConcurrentHashMap<>();

    public DerivativesService(DerivativesClient client, DerivativesEngine engine, DerivativesProperties properties,
            Clock marketDataClock, MarketDataProperties marketProperties, HistoryRecorder history, FundingHistoryRecovery fundingRecovery) {
        this.client = client; this.engine = engine; this.properties = properties;
        this.clock = marketDataClock; this.marketEnabled = marketProperties.enabled();
        this.history = history;
        this.fundingRecovery = fundingRecovery;
        observations.put("BINANCE_FUTURES", new Observation(enabled("BINANCE_FUTURES"), null, null, null));
        observations.put("BYBIT", new Observation(enabled("BYBIT"), null, null, null));
    }
    private boolean enabled(String id) {
        return marketEnabled && properties.enabled() && (id.equals("BYBIT") ? properties.bybitEnabled() : properties.binanceEnabled());
    }
    @Override public synchronized void start() {
        if (running || observations.values().stream().noneMatch(Observation::enabled)) return;
        for (String provider : observations.keySet()) if (enabled(provider)) {
            history.restore(provider, DerivativesSnapshot.class).ifPresent(saved -> observations.put(provider,
                    new Observation(true, saved.snapshot(), saved.attemptedAt(), "SUCCESS".equals(saved.status()) ? null : "이전 수집/저장 실패 · 갱신 대기")));
        }
        running = true;
        scheduler = Executors.newScheduledThreadPool(2, Thread.ofPlatform().daemon().name("derivatives-", 0).factory());
        for (String provider : List.of("BINANCE_FUTURES", "BYBIT")) if (enabled(provider)) {
            fundingWorkers.put(provider, Executors.newSingleThreadExecutor(
                    Thread.ofPlatform().daemon().name("funding-history-" + provider).factory()));
            fundingInFlight.put(provider, new AtomicBoolean());
            scheduler.scheduleWithFixedDelay(() -> refresh(provider), 0, properties.pollInterval().toMillis(), TimeUnit.MILLISECONDS);
        }
    }
    void refresh(String provider) {
        if (!running) return;
        var attemptedAt = clock.instant();
        try {
            var previous = observations.get(provider);
            var snapshot = FundingIntervalPolicy.mergeObservedSchedules(previous == null ? null : previous.snapshot(), client.fetch(provider),
                    previous == null || previous.error() == null);
            snapshot = fundingRecovery.mergeKnown(snapshot, previous == null ? null : previous.snapshot());
            if (!running) return;
            history.derivatives(snapshot, attemptedAt);
            observations.put(provider, new Observation(true, snapshot, attemptedAt, null));
            requestFundingRecovery(provider, snapshot);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!running) return;
            history.failure(provider, attemptedAt, failure instanceof HistoryRecorder.StorageFailure);
            Observation previous = observations.get(provider);
            // Never return payloads, stack traces, or credentials to the user-facing API.
            String error = failure instanceof HistoryRecorder.StorageFailure ? failure.getMessage()
                    : failure instanceof java.io.IOException && failure.getMessage() != null
                    && failure.getMessage().matches("HTTP \\d{3}") ? failure.getMessage() : "공개 API 수집/형식 확인 실패";
            observations.put(provider, new Observation(true, previous == null ? null : previous.snapshot(), attemptedAt, error));
            log.warn("Derivatives collection failed: provider={}, category={}", provider, error);
        }
    }
    private void requestFundingRecovery(String provider, DerivativesSnapshot snapshot) {
        var worker = fundingWorkers.get(provider);
        var inFlight = fundingInFlight.get(provider);
        if (!running || worker == null || inFlight == null || !inFlight.compareAndSet(false, true)) return;
        try {
            worker.execute(() -> {
                try { if (running) fundingRecovery.recover(snapshot); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                catch (RuntimeException failure) {
                    log.warn("Funding history worker failed: provider={}", provider);
                } finally { inFlight.set(false); }
            });
        } catch (RejectedExecutionException stopped) {
            // Shutdown can race with publication; it must never turn successful live data into an error.
            inFlight.set(false);
        }
    }
    public DerivativesContext context() { return contextAt(clock.instant()); }
    public List<FundingHistoryRecovery.Status> fundingRecoveryStatus() {
        var now = clock.instant();
        var retained = Map.copyOf(observations);
        return engine.analyze(retained, now, properties.staleAfter()).providers().stream()
                .map(provider -> fundingRecovery.status(provider.provider(), retained.get(provider.provider()), now, provider)).toList();
    }
    public DerivativesContext contextAt(java.time.Instant at) { return engine.analyze(Map.copyOf(observations), at, properties.staleAfter()); }
    /** One retained cache view for the scheduled publication and its Funding history calculations. */
    public record Captured(DerivativesContext context, Map<String, DerivativesSnapshot> snapshots) { }
    public Captured captureAt(java.time.Instant at) {
        var retained = Map.copyOf(observations);
        var snapshots = new java.util.LinkedHashMap<String, DerivativesSnapshot>();
        retained.forEach((provider, observation) -> {
            if (observation.snapshot() != null && !observation.snapshot().receivedAt().isAfter(at))
                snapshots.put(provider, observation.snapshot());
        });
        return new Captured(engine.analyze(retained, at, properties.staleAfter()), Map.copyOf(snapshots));
    }
    public List<FundingSchedule> fundingSchedulesAt(String provider, java.time.Instant at) {
        var observation = observations.get(provider);
        if (observation == null || observation.snapshot() == null || observation.snapshot().receivedAt().isAfter(at)) return List.of();
        return observation.snapshot().fundingSchedules().stream().filter(s -> !s.receivedAt().isAfter(at)).toList();
    }
    public java.util.Optional<DerivativesSnapshot> snapshotAt(String provider, java.time.Instant expectedReceipt, java.time.Instant asOf) {
        var observation = observations.get(provider);
        if (observation == null || observation.snapshot() == null || expectedReceipt == null
                || !expectedReceipt.equals(observation.snapshot().receivedAt()) || expectedReceipt.isAfter(asOf)) return java.util.Optional.empty();
        return java.util.Optional.of(observation.snapshot());
    }
    @Override public synchronized void stop() {
        running = false;
        if (scheduler != null) scheduler.shutdownNow();
        fundingWorkers.values().forEach(ExecutorService::shutdownNow);
        fundingWorkers.clear();
        fundingInFlight.clear();
    }
    @Override public boolean isRunning() { return running; }
}
