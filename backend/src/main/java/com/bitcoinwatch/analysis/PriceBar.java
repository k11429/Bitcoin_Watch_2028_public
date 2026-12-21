package com.bitcoinwatch.analysis;

import java.math.BigDecimal;
import java.time.Instant;

public record PriceBar(
        Instant openTime,
        BigDecimal open,
        BigDecimal high,
        BigDecimal low,
        BigDecimal close,
        BigDecimal volume
) {
}
