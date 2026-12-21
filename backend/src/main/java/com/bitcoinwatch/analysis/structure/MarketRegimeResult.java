package com.bitcoinwatch.analysis.structure;

import java.time.Instant;
import java.util.List;

public record MarketRegimeResult(
        Instant asOf,
        MarketRegime regime,
        Integer score,
        String summary,
        List<TimeframeRegimeEvidence> timeframes
) {
}
