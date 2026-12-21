package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.bitcoinwatch.analysis.PriceBar;

/** @deprecated Historical MA-only implementation; live requests use TrendStateEngine. */
@Deprecated
public class MarketRegimeEngine {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final Map<String, Integer> WEIGHTS = new LinkedHashMap<>();

    static {
        WEIGHTS.put("4h", 25);
        WEIGHTS.put("1d", 45);
        WEIGHTS.put("1w", 30);
    }

    public MarketRegimeResult analyze(Map<String, List<PriceBar>> barsByTimeframe) {
        List<TimeframeRegimeEvidence> evidence = new ArrayList<>();
        double weightedScore = 0;
        int availableWeight = 0;
        Instant asOf = null;

        for (Map.Entry<String, Integer> entry : WEIGHTS.entrySet()) {
            List<PriceBar> bars = barsByTimeframe.getOrDefault(entry.getKey(), List.of());
            if (bars.isEmpty()) continue;
            TimeframeRegimeEvidence timeframeEvidence = analyzeTimeframe(entry.getKey(), bars);
            evidence.add(timeframeEvidence);
            weightedScore += timeframeEvidence.score() * entry.getValue();
            availableWeight += entry.getValue();
            Instant timeframeAsOf = bars.getLast().openTime();
            if (asOf == null || timeframeAsOf.isAfter(asOf)) asOf = timeframeAsOf;
        }

        int score = availableWeight == 0 ? 50 : clamp((int) Math.round(weightedScore / availableWeight), 0, 100);
        MarketRegime regime = classify(score);
        return new MarketRegimeResult(asOf, regime, score, summary(regime), List.copyOf(evidence));
    }

    private TimeframeRegimeEvidence analyzeTimeframe(String timeframe, List<PriceBar> bars) {
        List<BigDecimal> closes = bars.stream().map(PriceBar::close).toList();
        BigDecimal close = closes.getLast();
        BigDecimal ma20 = sma(closes, 20, 0);
        BigDecimal ma60 = sma(closes, 60, 0);
        BigDecimal ma120 = sma(closes, 120, 0);
        BigDecimal ma200 = sma(closes, 200, 0);
        BigDecimal previousMa120 = sma(closes, 120, 10);
        BigDecimal slope = percentChange(previousMa120, ma120);
        List<String> reasons = new ArrayList<>();
        int score = 50;

        score += compare(close, ma200, 15, reasons, "가격이 MA200 위", "가격이 MA200 아래");
        score += compare(close, ma120, 12, reasons, "가격이 MA120 위", "가격이 MA120 아래");
        score += compare(ma120, ma200, 10, reasons, "MA120이 MA200 위", "MA120이 MA200 아래");
        score += compare(ma20, ma60, 5, reasons, "단기 배열 상승", "단기 배열 하락");
        if (slope != null) {
            if (slope.signum() > 0) {
                score += 8;
                reasons.add("MA120 기울기 상승");
            } else if (slope.signum() < 0) {
                score -= 8;
                reasons.add("MA120 기울기 하락");
            }
        }
        score = clamp(score, 0, 100);
        String trend = score >= 65 ? "BULL" : score <= 35 ? "BEAR" : "NEUTRAL";
        return new TimeframeRegimeEvidence(
                timeframe,
                score,
                trend,
                normalize(close),
                normalize(ma120),
                normalize(ma200),
                normalize(slope),
                List.copyOf(reasons)
        );
    }

    private int compare(
            BigDecimal left,
            BigDecimal right,
            int points,
            List<String> reasons,
            String positive,
            String negative
    ) {
        if (left == null || right == null) return 0;
        if (left.compareTo(right) >= 0) {
            reasons.add(positive);
            return points;
        }
        reasons.add(negative);
        return -points;
    }

    private BigDecimal sma(List<BigDecimal> values, int period, int offsetFromEnd) {
        int endExclusive = values.size() - offsetFromEnd;
        int start = endExclusive - period;
        if (start < 0 || endExclusive > values.size()) return null;
        BigDecimal sum = BigDecimal.ZERO;
        for (int index = start; index < endExclusive; index++) {
            sum = sum.add(values.get(index), MC);
        }
        return sum.divide(BigDecimal.valueOf(period), MC);
    }

    private BigDecimal percentChange(BigDecimal previous, BigDecimal current) {
        if (previous == null || current == null || previous.signum() == 0) return null;
        return current.subtract(previous, MC)
                .divide(previous, MC)
                .multiply(BigDecimal.valueOf(100), MC);
    }

    private MarketRegime classify(int score) {
        if (score >= 80) return MarketRegime.STRONG_BULL;
        if (score >= 60) return MarketRegime.BULL;
        if (score >= 40) return MarketRegime.NEUTRAL;
        if (score >= 20) return MarketRegime.RISK_OFF;
        return MarketRegime.BEAR;
    }

    private String summary(MarketRegime regime) {
        return switch (regime) {
            case INSUFFICIENT_DATA -> "추세 판단 근거가 부족합니다.";
            case STRONG_BULL -> "장·중·단기 추세가 함께 강한 상승 구조입니다.";
            case BULL -> "상승 우위지만 일부 시간봉의 확인이 더 필요합니다.";
            case NEUTRAL -> "상승과 하락 근거가 섞인 방향 탐색 구간입니다.";
            case RISK_OFF -> "주요 평균선 아래 압력이 커져 방어적 관찰이 필요합니다.";
            case BEAR -> "복수 시간봉에서 하락 구조가 겹친 약세 국면입니다.";
        };
    }

    private int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private BigDecimal normalize(BigDecimal value) {
        if (value == null) return null;
        BigDecimal rounded = value.setScale(12, RoundingMode.HALF_UP).stripTrailingZeros();
        return rounded.scale() < 0 ? rounded.setScale(0) : rounded;
    }

}
