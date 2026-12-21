package com.bitcoinwatch.market.derivatives;

import java.time.Instant;

/** Current instrument information has no historical effective date. Never invent one. */
public record FundingSchedule(String provider, String symbol, int intervalMinutes, String source,
        Instant receivedAt, Instant observedFrom, Instant effectiveFrom, Instant effectiveUntil) {
    public FundingSchedule {
        if (provider == null || symbol == null || source == null || source.isBlank() || receivedAt == null
                || observedFrom == null || observedFrom.isAfter(receivedAt) || intervalMinutes < 1 || intervalMinutes > 1440
                || effectiveFrom != null && effectiveUntil != null && !effectiveFrom.isBefore(effectiveUntil))
            throw new IllegalArgumentException("Invalid Funding schedule metadata");
    }
    public static FundingSchedule observed(String provider, int minutes, String source, Instant receivedAt) {
        return new FundingSchedule(provider, "BTCUSDT", minutes, source, receivedAt, receivedAt, null, null);
    }
}
