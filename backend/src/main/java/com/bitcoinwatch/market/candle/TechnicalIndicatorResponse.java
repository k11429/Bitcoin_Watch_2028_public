package com.bitcoinwatch.market.candle;

import java.time.Instant;

import com.bitcoinwatch.analysis.TechnicalIndicators;
import com.bitcoinwatch.market.MarketDataProviderId;

public record TechnicalIndicatorResponse(
        Instant asOf,
        MarketDataProviderId provider,
        String symbol,
        String timeframe,
        int candleCount,
        Instant latestCandleOpenTime,
        TechnicalIndicators indicators
) {
}
