package com.bitcoinwatch.system;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Best-effort process evidence. A missing heartbeat is never promoted to a precise outage time. */
@Component
public class RuntimeLedger implements SmartLifecycle {
    static final int HEARTBEAT_SECONDS = 60;
    private final RuntimeLedgerStore store;
    private final Clock clock;
    private final Supplier<ScheduledExecutorService> schedulerFactory;
    private volatile String sessionId;
    private volatile boolean running;
    private volatile boolean ready;
    private volatile boolean stored;
    private volatile boolean storageError;
    private volatile Instant startedAt;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> heartbeat;

    @Autowired
    public RuntimeLedger(RuntimeLedgerStore store) {
        this(store, Clock.systemUTC(), () -> Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("runtime-ledger-heartbeat").factory()));
    }

    RuntimeLedger(RuntimeLedgerStore store, Clock clock, ScheduledExecutorService scheduler) {
        this(store, clock, () -> scheduler);
    }

    RuntimeLedger(RuntimeLedgerStore store, Clock clock, Supplier<ScheduledExecutorService> schedulerFactory) {
        this.store = store; this.clock = clock; this.schedulerFactory = schedulerFactory;
    }

    @Override public synchronized void start() {
        if (running) return;
        running = true;
        ready = false; stored = false; storageError = false;
        sessionId = UUID.randomUUID().toString();
        startedAt = now();
        persistOpen();
        scheduler = schedulerFactory.get();
        heartbeat = scheduler.scheduleAtFixedRate(this::recordHeartbeat,
                HEARTBEAT_SECONDS, HEARTBEAT_SECONDS, TimeUnit.SECONDS);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void applicationReady() {
        ready = true;
        persistReady();
    }

    private void recordHeartbeat() {
        if (!running) return;
        if (!stored) persistOpen();
        if (ready) persistReady();
        if (!stored) return;
        try { store.heartbeat(sessionId, now()); storageError = false; }
        catch (RuntimeException failure) { storageError = true; }
    }

    private void persistOpen() {
        try { store.open(sessionId, startedAt); stored = true; storageError = false; }
        catch (RuntimeException failure) { storageError = true; }
    }

    private void persistReady() {
        if (!stored) persistOpen();
        if (!stored) return;
        try { store.ready(sessionId, now()); storageError = false; }
        catch (RuntimeException failure) { storageError = true; }
    }

    @Override public synchronized void stop() {
        if (!running) return;
        running = false;
        if (heartbeat != null) heartbeat.cancel(true);
        if (stored) {
            try { store.stop(sessionId, now(), ready); storageError = false; }
            catch (RuntimeException failure) { storageError = true; }
        }
        if (scheduler != null) scheduler.shutdownNow();
    }

    @Override public void stop(Runnable callback) { try { stop(); } finally { callback.run(); } }
    @Override public boolean isRunning() { return running; }
    @Override public boolean isAutoStartup() { return true; }
    @Override public int getPhase() { return Integer.MAX_VALUE; }

    public String sessionId() { return sessionId; }
    public boolean storageError() { return storageError; }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
}
