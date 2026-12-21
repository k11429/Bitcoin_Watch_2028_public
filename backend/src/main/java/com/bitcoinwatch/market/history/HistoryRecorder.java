package com.bitcoinwatch.market.history;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;

/** Outside the store transaction: failed commits must not publish a durable observation. */
@Service
public class HistoryRecorder {
    private final MarketHistoryStore store;
    private final Map<String, String> storageErrors = new ConcurrentHashMap<>();
    public HistoryRecorder(MarketHistoryStore store) { this.store = store; }
    public void environment(EnvironmentSnapshot snapshot, Instant attempted) {
        persist(snapshot.provider(), () -> store.saveEnvironment(snapshot, attempted));
    }
    public void derivatives(DerivativesSnapshot snapshot, Instant attempted) {
        persist(snapshot.provider(), () -> store.saveDerivatives(snapshot, attempted));
    }
    public void sentiment(com.bitcoinwatch.market.sentiment.FearGreedSnapshot snapshot, Instant attempted) {
        persist(com.bitcoinwatch.market.sentiment.FearGreedSnapshot.PROVIDER, () -> store.saveSentiment(snapshot, attempted));
    }
    private void persist(String provider, Runnable action) {
        try { action.run(); storageErrors.remove(provider); }
        catch (RuntimeException failure) { storageErrors.put(provider, "STORAGE_ERROR"); throw new StorageFailure(); }
    }
    public void failure(String provider, Instant attempted, boolean storage) {
        try { store.recordFailure(provider, attempted, storage ? "STORAGE_ERROR" : "SOURCE_ERROR"); }
        catch (RuntimeException unavailable) { storageErrors.put(provider, "STORAGE_ERROR"); }
    }
    public <T> Optional<MarketHistoryStore.Restored<T>> restore(String provider, Class<T> type) {
        try { return store.restore(provider, type); }
        catch (RuntimeException unavailable) { storageErrors.put(provider, "STORAGE_ERROR"); return Optional.empty(); }
    }
    public Map<String, String> storageErrors() { return Map.copyOf(storageErrors); }
    /** Clear only after the scheduled publication transaction has committed successfully. */
    public void publicationSucceeded() { storageErrors.remove("COMPOSITE_REGIME"); }
    public static class StorageFailure extends RuntimeException {
        public StorageFailure() { super("관측 이력 저장 실패 · 이번 자료는 판단에서 제외"); }
    }
}
