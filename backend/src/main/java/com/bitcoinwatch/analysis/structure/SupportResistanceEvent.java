package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** A frozen crossing observation, separate from today's nearest Zone candidates. */
public record SupportResistanceEvent(
        String id, String zoneId, String zoneVersion, String ruleVersion,
        String provider, String symbol, String timeframe, ZoneType type,
        BigDecimal lower, BigDecimal upper, Instant firstPivotTime, Instant pivotConfirmedAt, List<Instant> zonePivotTimes,
        Instant crossingCandleOpenTime, BigDecimal crossingClose, Instant occurredAt,
        Instant evidenceAvailableAt, Instant firstDetectedAt, boolean historicalReconstruction,
        String state, Instant confirmedAt, Instant invalidatedAt, Instant expiredAt,
        Instant evaluatedThrough, String quality, String explanation
) { }
