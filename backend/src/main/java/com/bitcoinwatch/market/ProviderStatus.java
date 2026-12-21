package com.bitcoinwatch.market;

import java.time.Instant;

public record ProviderStatus(
        MarketDataProviderId provider,
        String symbol,
        ProviderConnectionState state,
        boolean enabled,
        boolean connected,
        boolean stale,
        Long dataAgeMillis,
        Instant lastReceivedAt,
        Instant lastEventAt,
        int reconnectAttempts,
        Instant nextRetryAt,
        String lastError
) {
}
