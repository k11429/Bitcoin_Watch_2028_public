package com.bitcoinwatch.analysis.signal;

import java.time.Instant;
import java.util.List;

/** Additive, same-snapshot explanation. Never an input to the score or snapshot hash. */
public record SignalExplanation(String version, Instant asOf, String regimeSnapshotId,
        List<CoverageArea> coverageAreas, List<Item> riskItems, List<ScoreLimit> scoreLimits,
        Integer scoreCeiling, Integer scoreReduction, List<String> notes) {
    public static final String VERSION = "signal-explanation-v1";
    public record CoverageArea(String id, String label, String quality, int coveragePercent,
            int weightPercent, List<Item> items) { }
    public record Item(String id, String label, String status, String observed, String criterion,
            String detail, Instant observedAt, Instant receivedAt) { }
    public record ScoreLimit(String id, String label, Integer ceiling, boolean binding,
            String observed, String criterion, String detail) { }

    public static ScoreLimit limit(String id, String label, Integer ceiling, String observed, String criterion, String detail) {
        return new ScoreLimit(id, label, ceiling, false, observed, criterion, detail);
    }

    /** Marks jointly binding caps, not cumulative deductions; HELD has no numeric ceiling/reduction. */
    public SignalExplanation withLimits(List<ScoreLimit> limits, Integer raw, Integer score, int ceiling) {
        var finalized = limits.stream().map(l -> new ScoreLimit(l.id(), l.label(), l.ceiling(),
                score != null && raw != null && raw > ceiling && l.ceiling() != null && l.ceiling() == ceiling,
                l.observed(), l.criterion(), l.detail())).toList();
        return new SignalExplanation(version, asOf, regimeSnapshotId, coverageAreas, riskItems, finalized,
                score == null ? null : ceiling, score == null || raw == null ? null : raw - score, notes);
    }
}
