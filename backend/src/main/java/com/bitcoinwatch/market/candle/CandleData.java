package com.bitcoinwatch.market.candle;

import java.math.BigDecimal;
import java.time.Instant;

import com.bitcoinwatch.market.MarketDataProviderId;

public record CandleData(
        MarketDataProviderId provider,
        String symbol,
        CandleTimeframe timeframe,
        Instant openTime,
        Instant closeTime,
        BigDecimal openPrice,
        BigDecimal highPrice,
        BigDecimal lowPrice,
        BigDecimal closePrice,
        BigDecimal baseVolume,
        BigDecimal quoteVolume,
        boolean closed,
        CandleSource source,
        Instant eventTime,
        Instant receivedAt
) {
    public CandleData {
        if (provider == null || timeframe == null || source == null) {
            throw new IllegalArgumentException("Candle provider, timeframe, source는 필수입니다.");
        }
        if (symbol == null || symbol.isBlank()) {
            throw new IllegalArgumentException("Candle symbol은 필수입니다.");
        }
        if (openTime == null || closeTime == null || !closeTime.isAfter(openTime)) {
            throw new IllegalArgumentException("Candle 시간 범위가 올바르지 않습니다.");
        }
        if (eventTime == null || receivedAt == null) {
            throw new IllegalArgumentException("Candle eventTime과 receivedAt은 필수입니다.");
        }
        requireNonNegative(openPrice, "openPrice");
        requireNonNegative(highPrice, "highPrice");
        requireNonNegative(lowPrice, "lowPrice");
        requireNonNegative(closePrice, "closePrice");
        requireNonNegative(baseVolume, "baseVolume");
        requireNonNegative(quoteVolume, "quoteVolume");
        if (highPrice.compareTo(lowPrice) < 0
                || highPrice.compareTo(openPrice) < 0
                || highPrice.compareTo(closePrice) < 0
                || lowPrice.compareTo(openPrice) > 0
                || lowPrice.compareTo(closePrice) > 0) {
            throw new IllegalArgumentException("Candle OHLC 가격 관계가 올바르지 않습니다.");
        }
    }

    private static void requireNonNegative(BigDecimal value, String field) {
        if (value == null || value.signum() < 0) {
            throw new IllegalArgumentException("Candle " + field + "는 0 이상이어야 합니다.");
        }
    }
}
