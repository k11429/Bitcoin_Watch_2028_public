package com.bitcoinwatch.market.sentiment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.environment.EnvironmentProperties;
import com.bitcoinwatch.market.history.HistoryRecorder;

@Service
public class FearGreedService implements SmartLifecycle {
    private record State(FearGreedSnapshot snapshot, Instant attemptedAt, Instant nextAttemptAt, String error) { }
    private final FearGreedClient client;
    private final HistoryRecorder history;
    private final Clock clock;
    private final boolean enabled;
    private volatile State state = new State(null, null, null, null);
    private volatile boolean running;
    private ScheduledExecutorService scheduler;
    public FearGreedService(FearGreedClient client, HistoryRecorder history, Clock marketDataClock,
            MarketDataProperties market, EnvironmentProperties environment,
            @Value("${app.crypto-sentiment.enabled:true}") boolean enabled) {
        this.client = client; this.history = history; this.clock = marketDataClock;
        this.enabled = enabled && market.enabled() && environment.enabled();
    }
    @Override public synchronized void start() {
        if (running || !enabled) return;
        history.restore(FearGreedSnapshot.PROVIDER, FearGreedSnapshot.class).ifPresent(saved -> state = new State(
                saved.snapshot(), saved.attemptedAt(), null, "SUCCESS".equals(saved.status()) ? null : "이전 수집 실패 · 재확인 대기"));
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("crypto-sentiment-", 0).factory());
        scheduler.scheduleWithFixedDelay(this::refresh, 0, 15, TimeUnit.MINUTES);
    }
    // One bounded request per success/6h or failure/15m. UI reads never call the provider.
    synchronized void refresh() {
        var now = clock.instant();
        if (!running || state.nextAttemptAt() != null && now.isBefore(state.nextAttemptAt())) return;
        try {
            var snapshot = client.fetch();
            if (!running) return;
            history.sentiment(snapshot, now);
            state = new State(snapshot, now, clock.instant().plus(Duration.ofHours(6)), null);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!running) return;
            boolean storage = failure instanceof HistoryRecorder.StorageFailure;
            history.failure(FearGreedSnapshot.PROVIDER, now, storage);
            state = new State(state.snapshot(), now, clock.instant().plus(Duration.ofMinutes(15)), storage
                    ? "DB 저장 실패 · 이전 저장 자료 유지" : "원천 수집·응답 검증 실패 · 15분 후 재시도");
        }
    }
    public FearGreedEngine.Report report() {
        var current = state;
        return FearGreedEngine.analyze(enabled, current.snapshot(), current.attemptedAt(), current.nextAttemptAt(), current.error(), clock.instant());
    }
    @Override public void stop() { running = false; if (scheduler != null) scheduler.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
}
