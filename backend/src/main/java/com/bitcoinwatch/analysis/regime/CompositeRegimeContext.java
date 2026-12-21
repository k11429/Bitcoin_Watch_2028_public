package com.bitcoinwatch.analysis.regime;

import java.time.Instant;
import java.util.List;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.environment.EnvironmentContext;

public record CompositeRegimeContext(Instant asOf, String snapshotId, String ruleVersion, String market,
        String direction, String risk, String cycle, String quality, int coveragePercent, String confidence,
        String summary, List<Area> areas, List<String> conflicts, List<String> warnings, Inputs inputs) {
    public record Area(String id, String label, String role, String quality, int coveragePercent, String summary,
            List<Reason> reasons) { }
    public record Reason(String id, String text) { }
    /** Retained input values/timestamps/source links allow same-input replay, not historical-vintage backtesting. */
    public record Inputs(Instant capturedAt, String market, TrendStateResult trend,
            DerivativesContext derivatives, EnvironmentContext environment, boolean historicalReplayEligible) { }
}
