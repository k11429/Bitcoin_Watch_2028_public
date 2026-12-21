package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record SupportResistanceResult(
        Instant asOf,
        BigDecimal currentPrice,
        List<SupportResistanceZone> supports,
        List<SupportResistanceZone> resistances,
        String eventRuleVersion,
        String eventQuality,
        List<SupportResistanceEvent> recentEvents,
        List<String> eventWarnings
) {
    public SupportResistanceResult(Instant asOf, BigDecimal currentPrice, List<SupportResistanceZone> supports,
            List<SupportResistanceZone> resistances) {
        this(asOf, currentPrice, supports, resistances, SupportResistanceEventEngine.RULE_VERSION,
                "NOT_EVALUATED", List.of(), List.of());
    }

    public SupportResistanceResult withEvents(String quality, List<SupportResistanceEvent> events, List<String> warnings) {
        return new SupportResistanceResult(asOf, currentPrice, supports, resistances,
                SupportResistanceEventEngine.RULE_VERSION, quality, events, warnings);
    }
}
