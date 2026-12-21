package com.bitcoinwatch.analysis;

import java.math.BigDecimal;

public record TechnicalIndicators(
        BigDecimal ma20,
        BigDecimal ma60,
        BigDecimal ma120,
        BigDecimal ma200,
        BigDecimal ema20,
        BigDecimal ema50,
        BigDecimal rsi14,
        BigDecimal macd,
        BigDecimal macdSignal,
        BigDecimal macdHistogram,
        BigDecimal atr14,
        BigDecimal bollingerMiddle,
        BigDecimal bollingerUpper,
        BigDecimal bollingerLower,
        BigDecimal volume,
        BigDecimal volumeMa20
) {
}
