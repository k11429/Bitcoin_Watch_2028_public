package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.util.List;

public record TimeframeRegimeEvidence(
        String timeframe,
        Integer score,
        String trend,
        BigDecimal close,
        BigDecimal ma120,
        BigDecimal ma200,
        BigDecimal ma120SlopePercent,
        List<String> reasons
) {
}
