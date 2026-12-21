package com.bitcoinwatch.market.history;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.environment.EnvironmentClient;
import com.bitcoinwatch.market.environment.EnvironmentProperties;
import com.bitcoinwatch.market.derivatives.DerivativesClient;
import com.bitcoinwatch.market.derivatives.DerivativesProperties;

@Service
public class HistoryRecoveryService implements SmartLifecycle {
    private final HistoryRecoveryStore store;
    private final EnvironmentClient environment;
    private final DerivativesClient derivatives;
    private final EnvironmentProperties envProperties;
    private final DerivativesProperties derivativeProperties;
    private final MarketDataProperties marketProperties;
    private final Clock clock;
    private final boolean enabled;
    private volatile boolean running;
    private volatile boolean storageUnavailable;
    private ScheduledExecutorService scheduler;
    public HistoryRecoveryService(HistoryRecoveryStore store, EnvironmentClient environment, DerivativesClient derivatives,
            EnvironmentProperties envProperties, DerivativesProperties derivativeProperties, MarketDataProperties marketProperties,
            Clock marketDataClock, @Value("${app.history-recovery.enabled:true}") boolean enabled) {
        this.store = store; this.environment = environment; this.derivatives = derivatives; this.envProperties = envProperties;
        this.derivativeProperties = derivativeProperties; this.marketProperties = marketProperties; this.clock = marketDataClock; this.enabled = enabled;
    }
    @Override public synchronized void start() {
        if (running || !enabled || !marketProperties.enabled()) return;
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("history-recovery").factory());
        scheduler.scheduleWithFixedDelay(this::tick, 45, 60, TimeUnit.SECONDS);
    }
    void tick() {
        if (!running) return;
        try {
            for (var state : store.states()) {
                if (!running) return;
                if (state.nextAttemptAt() != null && state.nextAttemptAt().isAfter(clock.instant())) continue;
                if (!store.claim(state, clock.instant())) continue;
                try { recover(state); }
                catch (Exception failure) {
                    if (failure instanceof InterruptedException) { Thread.currentThread().interrupt(); return; }
                    store.failure(state); // Persist retry scheduling, never raw upstream error payloads.
                }
            }
            storageUnavailable = false;
        } catch (RuntimeException storageFailure) { storageUnavailable = true; }
    }
    private boolean providerEnabled(String collector) {
        return switch (collector) {
            case "BINANCE_FUTURES" -> derivativeProperties.enabled() && derivativeProperties.binanceEnabled();
            case "BYBIT" -> derivativeProperties.enabled() && derivativeProperties.bybitEnabled();
            case "COINMETRICS" -> envProperties.enabled() && envProperties.coinmetricsEnabled();
            case "COINGECKO" -> envProperties.enabled() && envProperties.coingeckoEnabled();
            default -> envProperties.enabled() && envProperties.fredEnabled();
        };
    }
    void recover(HistoryRecoveryStore.State state) throws Exception {
        String collector = state.collector();
        if (!providerEnabled(collector)) { store.idle(state, "DISABLED"); return; }
        if (collector.equals("COINGECKO")) { store.idle(state, "UNSUPPORTED"); return; }
        // First catch up recent outages; older comparison work must not starve the forward cursor.
        var window = HistoryRecoveryPlan.next(collector, state.cursorAt(), state.attemptedAt() == null, clock.instant());
        HistoryRecoveryStore.Gap retry = null;
        if (window == null) {
            retry = store.retry(collector, clock.instant());
            if (retry != null && retry.from().isBefore(HistoryRecoveryPlan.floor(collector, clock.instant()))) {
                store.expire(retry); retry = null;
            }
            if (retry == null && HistoryRecoveryPlan.derivatives(collector)) {
                String source = (collector.equals("BYBIT") ? derivativeProperties.bybitBaseUri() : derivativeProperties.binanceBaseUri()).toString();
                store.queueOiComparisonHistory(collector, source);
                retry = store.retry(collector, clock.instant());
            }
            if (retry != null) window = new HistoryRecoveryPlan.Window(retry.from(), retry.to(), null);
        }
        if (window == null) { store.idle(state, "SCANNED"); return; }
        var requested = window;
        List<HistoryObservation> points = HistoryRecoveryPlan.derivatives(collector)
                ? HistoryBatchMapper.derivatives(derivatives.fetchHistory(collector, window.from(), window.to()))
                : HistoryBatchMapper.environment(environment.fetchHistory(collector, window.from(), window.to()));
        var filtered = points.stream().filter(p -> {
            var at = HistoryRecoveryPlan.derivatives(collector) ? p.end() : p.start();
            return !at.isBefore(requested.from()) && at.isBefore(requested.to());
        }).toList();
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        String comparisonSource = HistoryRecoveryPlan.derivatives(collector)
                ? (collector.equals("BYBIT") ? derivativeProperties.bybitBaseUri() : derivativeProperties.binanceBaseUri()).toString() : null;
        store.savePage(state, window, filtered, retry, comparisonSource);
    }
    public Object status() {
        return Map.of("enabled", enabled && marketProperties.enabled(), "running", running, "storageUnavailable", storageUnavailable,
                "collectors", store.states(), "gaps", store.gaps(), "note",
                "OI는 최근 8일의 같은 원천·수량 기준 자료를 추가 점검하고 미확보 구간을 보충합니다. 조회 완료는 모든 원천 자료의 완전성을 뜻하지 않습니다. 정산 전 Funding 예상치, 도미넌스·시총·24시간 거래대금의 과거 시점 값과 중단 중 Regime 판단은 복구하지 않습니다.");
    }
    @Override public synchronized void stop() { running = false; if (scheduler != null) scheduler.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
}
