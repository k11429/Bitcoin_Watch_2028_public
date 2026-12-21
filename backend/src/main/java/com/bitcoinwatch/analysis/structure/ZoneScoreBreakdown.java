package com.bitcoinwatch.analysis.structure;

public record ZoneScoreBreakdown(
        int touch,
        int volume,
        int bounce,
        int recency,
        int movingAverageConfluence
) {
    public int total() {
        return touch + volume + bounce + recency + movingAverageConfluence;
    }
}
