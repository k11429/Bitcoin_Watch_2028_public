package com.bitcoinwatch.market;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record MarketTicker(
        MarketDataProviderId provider,
        String symbol,
        String baseAsset,
        String quoteAsset,
        BigDecimal price,
        BigDecimal signedChangeRate24h,
        BigDecimal quoteVolume24h,
        Instant eventTime,
        Instant receivedAt,
        MarketDataTransport transport
) {
    public MarketTicker {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(baseAsset, "baseAsset");
        Objects.requireNonNull(quoteAsset, "quoteAsset");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(eventTime, "eventTime");
        Objects.requireNonNull(receivedAt, "receivedAt");
        Objects.requireNonNull(transport, "transport");
        if (price.signum() <= 0) {
            throw new IllegalArgumentException("Market price must be positive");
        }
    }
}
