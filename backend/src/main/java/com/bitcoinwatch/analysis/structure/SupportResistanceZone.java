package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record SupportResistanceZone(
        ZoneType type,
        BigDecimal lower,
        BigDecimal upper,
        BigDecimal midpoint,
        int score,
        ZoneState state,
        BigDecimal distancePercent,
        int touchCount,
        Instant firstPivotTime,
        Instant confirmedAt,
        Instant lastTouchedAt,
        ZoneScoreBreakdown breakdown,
        List<String> evidence,
        List<Instant> pivotTimes
) {
}
