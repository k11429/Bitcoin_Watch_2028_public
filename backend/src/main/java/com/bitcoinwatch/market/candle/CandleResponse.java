package com.bitcoinwatch.market.candle;

import java.math.BigDecimal;
import java.time.Instant;

import com.bitcoinwatch.market.MarketDataProviderId;

public record CandleResponse(
        MarketDataProviderId provider,
        String symbol,
        String timeframe,
        Instant openTime,
        Instant closeTime,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        BigDecimal volume,
        BigDecimal quoteVolume,
        boolean closed,
        CandleSource source,
        Instant eventTime,
        Instant receivedAt
) {
    static CandleResponse from(MarketCandle candle) {
        return new CandleResponse(
                candle.getProvider(), candle.getSymbol(), candle.getTimeframe().code(),
                candle.getOpenTime(), candle.getCloseTime(), candle.getOpenPrice(),
                candle.getHighPrice(), candle.getLowPrice(), candle.getClosePrice(),
                candle.getBaseVolume(), candle.getQuoteVolume(), candle.isClosed(),
                candle.getSource(), candle.getEventTime(), candle.getReceivedAt()
        );
    }
}
