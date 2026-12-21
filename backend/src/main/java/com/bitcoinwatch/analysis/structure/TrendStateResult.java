package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Technical trend only: neither a composite market regime nor a probability. */
public record TrendStateResult(
        Instant asOf, String ruleVersion, String candlePolicy, String state,
        Integer score, String quality, int coveragePercent, String summary,
        List<TimeframeEvidence> timeframes
) {
    public record TimeframeEvidence(
            String timeframe, int weight, Instant asOf, Instant receivedAt, BigDecimal close,
            int candleCount, int excludedOpenCandles, String status,
            String state, Integer score, int coveragePercent,
            List<Contribution> contributions, List<String> warnings, MovementEvidence movement
    ) {
        public TimeframeEvidence {
            // Old stored snapshots did not calculate movement; absence must not imply zero movement.
            movement = movement == null ? MovementEvidence.unavailable("LEGACY_UNVERIFIED", 10,
                    null, null, "이전 결과에는 실제 변화 크기 자료가 없습니다. 새 분석 결과에서 확인합니다.") : movement;
        }

        public TimeframeEvidence(String timeframe, int weight, Instant asOf, Instant receivedAt, BigDecimal close,
                int candleCount, int excludedOpenCandles, String status, String state, Integer score,
                int coveragePercent, List<Contribution> contributions, List<String> warnings) {
            this(timeframe, weight, asOf, receivedAt, close, candleCount, excludedOpenCandles, status,
                    state, score, coveragePercent, contributions, warnings, null);
        }
    }

    /** Descriptive movement, kept independent of directional points, weights and classification. */
    public record MovementEvidence(
            String status, int lookbackBars, Instant from, Instant to,
            BigDecimal closeChangePercent, BigDecimal ma120ChangePercent,
            BigDecimal ma120SlopeAtrPerBar, BigDecimal atr14, String explanation
    ) {
        public static MovementEvidence unavailable(String status, int lookbackBars, Instant from, Instant to,
                String explanation) {
            return new MovementEvidence(status, lookbackBars, from, to, null, null, null, null, explanation);
        }
    }

    public record Contribution(
            String id, String label, Integer points, int maximumPoints,
            BigDecimal value, String unit, String explanation
    ) { }
}
