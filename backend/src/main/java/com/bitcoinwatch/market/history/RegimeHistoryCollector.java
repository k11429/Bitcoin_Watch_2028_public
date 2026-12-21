package com.bitcoinwatch.market.history;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;
import org.springframework.context.SmartLifecycle;
import com.bitcoinwatch.market.MarketDataProperties;

/** Five-minute independent capture, never one write per viewer/request. */
@Service
public class RegimeHistoryCollector implements SmartLifecycle {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(RegimeHistoryCollector.class);
    private final AnalysisPublicationService publications;
    private final HistoryRecorder recorder;
    private final Clock clock;
    private final boolean enabled;
    private volatile boolean running;
    private volatile String status = "WAITING";
    private volatile java.time.Instant attemptedAt;
    private volatile java.time.Instant succeededAt;
    private volatile String lastPublicationId;
    private ScheduledExecutorService scheduler;
    public RegimeHistoryCollector(AnalysisPublicationService publications, HistoryRecorder recorder,
            Clock marketDataClock, MarketDataProperties properties) {
        this.publications = publications; this.recorder = recorder; this.clock = marketDataClock; this.enabled = properties.enabled();
    }
    @Override public synchronized void start() {
        if (running || !enabled) return;
        running = true;
        scheduler = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("regime-history").factory());
        scheduler.scheduleWithFixedDelay(this::capture, 30, 300, TimeUnit.SECONDS);
    }
    public void capture() {
        if (!running) return;
        var at = clock.instant();
        attemptedAt = at;
        try {
            var saved = publications.capture(); // The transaction has committed before this method returns.
            recorder.publicationSucceeded();
            lastPublicationId = saved.id(); succeededAt = clock.instant(); status = "SUCCESS";
        } catch (RuntimeException failure) {
            status = "STORAGE_ERROR"; recorder.failure("COMPOSITE_REGIME", at, true);
            log.warn("Scheduled publication failed: category={}, reason={}", failure.getClass().getSimpleName(), safeReason(failure));
        }
    }
    public String status() { return status; }
    public record CaptureStatus(boolean enabled, String status, java.time.Instant attemptedAt,
            java.time.Instant succeededAt, String lastPublicationId, int intervalSeconds) { }
    public CaptureStatus captureStatus() {
        return new CaptureStatus(enabled, enabled ? status : "DISABLED", attemptedAt, succeededAt, lastPublicationId, 300);
    }
    static String safeReason(RuntimeException failure) {
        String message = failure.getMessage();
        // Only known constant contract errors, never SQL statements, payloads, upstream messages or credentials.
        if (message != null && java.util.Set.of(
                "Snapshot references unpersisted collection", "Regime snapshot identity has conflicting input",
                "Publication inputs must share an available evaluation time", "Publication references an unavailable collection",
                "Collection references an observation received later than its source", "Publication references an unavailable observation",
                "Environment current value has no persisted observation period", "Environment current input disagrees with its persisted collection",
                "Environment collection has missing or conflicting source definitions",
                "Publication requires the exact retained derivatives source metadata", "Retained derivatives input disagrees with its persisted collection",
                "Publication contains unrelated derivatives source metadata", "Invalid publication candle version",
                "Publication references an unpersisted candle version", "Invalid publication Zone ledger time or scope",
                "Publication Zone ledger watermark does not match its persisted scope", "Publication references a future Zone event",
                "Publication references an unpersisted Zone event version", "Publication clock moved backwards",
                "Publication exceeds 2 MiB; no evidence was truncated", "Publication identity has conflicting input; original retained"
        ).contains(message)) return message;
        return "CAPTURE_OR_STORAGE_FAILURE";
    }
    @Override public synchronized void stop() { running = false; if (scheduler != null) scheduler.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
}
