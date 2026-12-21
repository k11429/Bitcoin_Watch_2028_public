package com.bitcoinwatch.market.candle;

import java.time.Instant;
import java.util.List;

import com.bitcoinwatch.market.MarketDataProviderId;

public record CandleSeriesResponse(
        Instant asOf,
        MarketDataProviderId provider,
        String symbol,
        String timeframe,
        List<CandleResponse> candles,
        List<CandleGap> gaps
) {
}
