package com.bitcoinwatch.market.derivatives;

import com.bitcoinwatch.market.MarketDataProperties;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

/** Independent collector: a quote failure cannot invalidate settled Funding/OI or risk rules. */
@Service
public class FundingQuoteService implements SmartLifecycle {
    private final FundingQuoteClient client;
    private final FundingQuoteStore store;
    private final DerivativesProperties properties;
    private final Clock clock;
    private final boolean marketEnabled;
    private final Map<String, FundingQuoteStore.State> states = new ConcurrentHashMap<>();
    private final Map<String, String> storageErrors = new ConcurrentHashMap<>();
    private volatile boolean running;
    private ScheduledExecutorService worker;
    public FundingQuoteService(FundingQuoteClient client, FundingQuoteStore store, DerivativesProperties properties,
            MarketDataProperties marketProperties, Clock marketDataClock) {
        this.client = client; this.store = store; this.properties = properties; this.clock = marketDataClock;
        this.marketEnabled = marketProperties.enabled();
    }
    boolean enabled(String provider) {
        return marketEnabled && properties.enabled() && (provider.equals("BYBIT") ? properties.bybitEnabled() : properties.binanceEnabled());
    }
    public Map<String, FundingQuoteStore.State> capture() { return Map.copyOf(states); }
    public Map<String, String> storageErrors() { return Map.copyOf(storageErrors); }
    @Override public synchronized void start() {
        if (running) return;
        running = true;
        worker = Executors.newScheduledThreadPool(2, Thread.ofPlatform().daemon().name("funding-quote-", 0).factory());
        for (var provider : List.of("BINANCE_FUTURES", "BYBIT")) {
            if (!enabled(provider)) { states.put(provider, new FundingQuoteStore.State(null, null, "DISABLED")); continue; }
            try { states.put(provider, store.restore(provider, clock.instant())); }
            catch (RuntimeException failed) {
                storageErrors.put(provider, "STORAGE_ERROR");
                states.put(provider, new FundingQuoteStore.State(null, null, "STORAGE_ERROR"));
            }
            worker.scheduleWithFixedDelay(() -> refresh(provider), 0, properties.pollInterval().toMillis(), TimeUnit.MILLISECONDS);
        }
    }
    void refresh(String provider) {
        if (!running) return;
        var attempted = clock.instant();
        var runId = java.util.UUID.randomUUID().toString();
        String category = "SOURCE_ERROR";
        try {
            var quote = client.fetch(provider);
            if (!running) return;
            category = "STORAGE_ERROR";
            store.save(quote, attempted, runId);
            storageErrors.remove(provider);
            states.put(provider, new FundingQuoteStore.State(quote, attempted, "SUCCESS"));
        } catch (Exception failed) {
            if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!running) return;
            try { store.failure(provider, attempted, category, runId); } catch (RuntimeException ignored) { category = "STORAGE_ERROR"; }
            if (category.equals("STORAGE_ERROR")) storageErrors.put(provider, "STORAGE_ERROR");
            var previous = states.get(provider);
            states.put(provider, new FundingQuoteStore.State(previous == null ? null : previous.quote(), attempted, category));
            LoggerFactory.getLogger(getClass()).warn("Live Funding collection failed: provider={}, category={}", provider, category);
        }
    }
    @Override public synchronized void stop() { running = false; if (worker != null) worker.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
}
