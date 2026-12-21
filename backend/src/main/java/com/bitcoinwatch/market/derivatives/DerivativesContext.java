package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record DerivativesContext(
        Instant asOf, String ruleVersion, String state, String quality,
        int coveragePercent, String summary, List<ProviderContext> providers
) {
    public record ProviderContext(
            String provider, String symbol, String status, String state,
            Instant receivedAt, Instant lastAttemptAt, String source, String openInterestBasis,
            Metrics metrics, List<Evidence> evidence, List<String> warnings,
            String priceOiState, String priceOiQuality, String fundingQuality, List<RiskSignal> riskSignals
    ) {
        public ProviderContext {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
            warnings = warnings == null ? List.of() : List.copyOf(warnings);
            priceOiState = priceOiState == null ? "INSUFFICIENT_DATA" : priceOiState;
            priceOiQuality = priceOiQuality == null ? "LEGACY_UNVERIFIED" : priceOiQuality;
            fundingQuality = fundingQuality == null ? "LEGACY_UNVERIFIED" : fundingQuality;
            riskSignals = riskSignals == null ? List.of() : List.copyOf(riskSignals);
        }
        /** Old stored inputs remain readable; they are not silently certified by the new policy. */
        public ProviderContext(String provider, String symbol, String status, String state,
                Instant receivedAt, Instant lastAttemptAt, String source, String openInterestBasis,
                Metrics metrics, List<Evidence> evidence, List<String> warnings) {
            this(provider, symbol, status, state, receivedAt, lastAttemptAt, source, openInterestBasis,
                    metrics, evidence, warnings, null, null, null, List.of());
        }
    }
    public record Metrics(
            Instant windowStart, Instant windowEnd, BigDecimal priceUsdt,
            BigDecimal openInterestBtc, BigDecimal openInterestNotionalUsdt,
            BigDecimal priceChangePercent, BigDecimal openInterestChangePercent,
            Instant fundingAt, BigDecimal fundingRatePercent,
            BigDecimal fundingIntervalHours, BigDecimal fundingRate8hPercent
    ) { }
    public record Evidence(String id, String text) { }
    public record RiskSignal(String id, String code, String severity, Instant observedAt, List<String> evidenceIds) {
        public RiskSignal { evidenceIds = List.copyOf(evidenceIds); }
    }
}
