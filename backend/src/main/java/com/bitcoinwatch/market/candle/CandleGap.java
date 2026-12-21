package com.bitcoinwatch.market.candle;

import java.time.Instant;

public record CandleGap(
        Instant missingFrom,
        Instant missingTo,
        long missingCount
) {
}
