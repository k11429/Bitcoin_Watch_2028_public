package com.bitcoinwatch.market.environment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record EnvironmentContext(Instant asOf, String ruleVersion, String quality, int coveragePercent,
        List<Domain> domains, List<String> limitations) {
    public record Domain(String id, String label, String quality, int coveragePercent, String summary, List<Metric> metrics) { }
    public record Metric(String id, String label, String provider, String source, String status,
            BigDecimal value, String unit, Instant periodStart, Instant periodEnd, Instant receivedAt,
            Instant lastAttemptAt, BigDecimal changePercent, String interpretation, String formula, List<String> warnings) { }
}
