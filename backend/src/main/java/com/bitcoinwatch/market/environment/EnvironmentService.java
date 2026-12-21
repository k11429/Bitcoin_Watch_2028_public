package com.bitcoinwatch.market.environment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.environment.EnvironmentEngine.Observation;
import com.bitcoinwatch.market.history.HistoryRecorder;

@Service
@EnableConfigurationProperties(EnvironmentProperties.class)
public class EnvironmentService implements SmartLifecycle {
    static final List<String> PROVIDERS = List.of("FRED_VIX", "FRED_YIELD", "COINGECKO", "COINMETRICS");
    private final EnvironmentClient client;
    private final EnvironmentEngine engine;
    private final EnvironmentProperties properties;
    private final Clock clock;
    private final HistoryRecorder history;
    private final Map<String, Observation> observations = new ConcurrentHashMap<>();
    private final Map<String, Object> providerLocks = new ConcurrentHashMap<>();
    private volatile boolean running;
    private ScheduledExecutorService scheduler;
    private Instant lastMarketRequest;
    public EnvironmentService(EnvironmentClient client, EnvironmentEngine engine, EnvironmentProperties properties,
            Clock marketDataClock, MarketDataProperties marketProperties, HistoryRecorder history) {
        this.client = client; this.engine = engine; this.properties = properties; this.clock = marketDataClock;
        this.history = history;
        for (String provider : PROVIDERS) {
            boolean enabled = marketProperties.enabled() && properties.enabled() && switch (provider) {
                case "FRED_VIX", "FRED_YIELD" -> properties.fredEnabled();
                case "COINGECKO" -> properties.coingeckoEnabled();
                default -> properties.coinmetricsEnabled();
            };
            observations.put(provider, new Observation(enabled, null, null, null));
            providerLocks.put(provider, new Object());
        }
    }
    @Override public synchronized void start() {
        if (running || observations.values().stream().noneMatch(Observation::enabled)) return;
        for (String provider : PROVIDERS) if (observations.get(provider).enabled()) {
            history.restore(provider, EnvironmentSnapshot.class).ifPresent(saved -> observations.put(provider,
                    new Observation(true, saved.snapshot(), saved.attemptedAt(), "SUCCESS".equals(saved.status()) ? null : "이전 수집/저장 실패 · 갱신 대기")));
        }
        running = true;
        scheduler = Executors.newScheduledThreadPool(4, Thread.ofPlatform().daemon().name("environment-", 0).factory());
        for (String provider : PROVIDERS) if (observations.get(provider).enabled()) {
            if (provider.equals("COINGECKO")) lastMarketRequest = clock.instant();
            if (provider.equals("COINGECKO") && properties.coingeckoDemoKey().isBlank()) scheduler.execute(() -> refresh(provider));
            else scheduler.scheduleWithFixedDelay(() -> refresh(provider), 0, provider.equals("COINGECKO") ? 30 : 360, TimeUnit.MINUTES);
        }
    }
    void refresh(String provider) {
        Object lock = providerLocks.get(provider);
        if (lock == null) throw new IllegalArgumentException("Unknown environment provider");
        synchronized (lock) { collect(provider); }
    }
    private void collect(String provider) {
        if (!running || !observations.get(provider).enabled()) return;
        Instant attemptedAt = clock.instant();
        try {
            var snapshot = client.fetch(provider);
            if (running) {
                history.environment(snapshot, attemptedAt);
                observations.put(provider, new Observation(true, snapshot, attemptedAt, null));
            }
        }
        catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!running) return;
            Observation previous = observations.get(provider);
            history.failure(provider, attemptedAt, error instanceof HistoryRecorder.StorageFailure);
            String safeError = error instanceof HistoryRecorder.StorageFailure ? error.getMessage()
                    : error instanceof java.io.IOException && error.getMessage() != null && error.getMessage().matches("HTTP \\d{3}")
                    ? error.getMessage() : "공개 데이터 수집/형식 확인 실패";
            observations.put(provider, new Observation(true, previous.snapshot(), attemptedAt, safeError));
        }
    }
    public synchronized boolean refreshMarket() {
        if (!running || !observations.get("COINGECKO").enabled() || lastMarketRequest != null
                && clock.instant().isBefore(lastMarketRequest.plus(Duration.ofMinutes(15)))) return false;
        lastMarketRequest = clock.instant();
        scheduler.execute(() -> refresh("COINGECKO"));
        return true;
    }
    public EnvironmentContext context() { return contextAt(clock.instant()); }
    public EnvironmentContext contextAt(Instant at) { return engine.analyze(Map.copyOf(observations), at, !properties.coingeckoDemoKey().isBlank()); }
    @Override public synchronized void stop() { running = false; if (scheduler != null) scheduler.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
}
