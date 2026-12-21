package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Public BTCUSDT linear perpetual data, never an account or a trading API. */
public record DerivativesSnapshot(
        String provider, Instant receivedAt, String source,
        List<Point> funding, List<Point> openInterestBtc, List<Point> pricesUsdt,
        String openInterestBasis, List<FundingSchedule> fundingSchedules, String fundingMetadataStatus
) {
    public DerivativesSnapshot {
        funding = List.copyOf(funding);
        openInterestBtc = List.copyOf(openInterestBtc);
        pricesUsdt = List.copyOf(pricesUsdt);
        fundingSchedules = fundingSchedules == null ? List.of() : List.copyOf(fundingSchedules);
        fundingMetadataStatus = fundingMetadataStatus == null ? "UNAVAILABLE" : fundingMetadataStatus;
    }
    public DerivativesSnapshot(String provider, Instant receivedAt, String source, List<Point> funding,
            List<Point> openInterestBtc, List<Point> pricesUsdt, String openInterestBasis) {
        this(provider, receivedAt, source, funding, openInterestBtc, pricesUsdt, openInterestBasis, List.of(), "UNAVAILABLE");
    }
    public record Point(Instant at, BigDecimal value) { }
}
