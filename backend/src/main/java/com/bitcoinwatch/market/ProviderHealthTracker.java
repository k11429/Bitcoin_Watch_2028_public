package com.bitcoinwatch.market;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

final class ProviderHealthTracker {

    private static final int MAX_ERROR_LENGTH = 240;

    private final MarketDataProviderId provider;
    private final String symbol;
    private final boolean enabled;
    private final Duration staleAfter;
    private final Clock clock;

    private volatile ProviderConnectionState state;
    private volatile boolean connected;
    private volatile Instant lastReceivedAt;
    private volatile Instant lastEventAt;
    private volatile int reconnectAttempts;
    private volatile Instant nextRetryAt;
    private volatile String lastError;

    ProviderHealthTracker(
            MarketDataProviderId provider,
            String symbol,
            boolean enabled,
            Duration staleAfter,
            Clock clock
    ) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.enabled = enabled;
        this.staleAfter = Objects.requireNonNull(staleAfter, "staleAfter");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.state = enabled ? ProviderConnectionState.STOPPED : ProviderConnectionState.DISABLED;
    }

    void connecting() {
        if (!enabled) {
            return;
        }
        connected = false;
        state = ProviderConnectionState.CONNECTING;
        nextRetryAt = null;
    }

    void connected() {
        if (!enabled) {
            return;
        }
        connected = true;
        state = ProviderConnectionState.CONNECTING;
        nextRetryAt = null;
    }

    void received(Instant eventTime, MarketDataTransport transport) {
        if (!enabled) {
            return;
        }
        lastReceivedAt = clock.instant();
        lastEventAt = eventTime;
        lastError = null;
        if (transport == MarketDataTransport.WEBSOCKET) {
            connected = true;
            state = ProviderConnectionState.LIVE;
            reconnectAttempts = 0;
            nextRetryAt = null;
        }
    }

    void reconnectScheduled(int attempts, Instant retryAt, Throwable error) {
        if (!enabled) {
            return;
        }
        connected = false;
        state = ProviderConnectionState.DEGRADED;
        reconnectAttempts = attempts;
        nextRetryAt = retryAt;
        lastError = safeMessage(error);
    }

    void initializationFailed(Throwable error) {
        if (!enabled || state == ProviderConnectionState.LIVE) {
            return;
        }
        state = ProviderConnectionState.DEGRADED;
        lastError = safeMessage(error);
    }

    void stopped() {
        connected = false;
        state = enabled ? ProviderConnectionState.STOPPED : ProviderConnectionState.DISABLED;
        nextRetryAt = null;
    }

    ProviderStatus snapshot() {
        return snapshot(clock.instant());
    }

    ProviderStatus snapshot(Instant now) {
        Long ageMillis = lastReceivedAt == null
                ? null
                : Math.max(0, Duration.between(lastReceivedAt, now).toMillis());
        boolean stale = enabled && (lastReceivedAt == null || ageMillis > staleAfter.toMillis());
        ProviderConnectionState reportedState = state;
        if (stale && connected) {
            reportedState = ProviderConnectionState.STALE;
        }
        return new ProviderStatus(
                provider,
                symbol,
                reportedState,
                enabled,
                connected,
                stale,
                ageMillis,
                lastReceivedAt,
                lastEventAt,
                reconnectAttempts,
                nextRetryAt,
                lastError
        );
    }

    private static String safeMessage(Throwable error) {
        if (error == null) {
            return null;
        }
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String message = root.getClass().getSimpleName() + ": " + String.valueOf(root.getMessage());
        return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
    }
}
