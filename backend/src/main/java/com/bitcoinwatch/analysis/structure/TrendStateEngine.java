package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult.Contribution;
import com.bitcoinwatch.analysis.structure.TrendStateResult.MovementEvidence;
import com.bitcoinwatch.analysis.structure.TrendStateResult.TimeframeEvidence;
import org.springframework.stereotype.Component;

@Component
public class TrendStateEngine {
    public static final String RULE_VERSION = "trend-v2.1";
    private static final int MOVEMENT_LOOKBACK_BARS = 10;
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final List<String> TIMEFRAMES = List.of("4h", "1d", "1w");
    private static final Map<String, Integer> WEIGHTS = Map.of("4h", 25, "1d", 45, "1w", 30);
    private static final Map<String, Duration> PERIODS = Map.of(
            "4h", Duration.ofHours(4), "1d", Duration.ofDays(1), "1w", Duration.ofDays(7));
    private final TechnicalIndicatorEngine indicators = new TechnicalIndicatorEngine();

    public record Candle(PriceBar bar, Instant closeTime, boolean closed, Instant receivedAt) { }

    public TrendStateResult analyze(Map<String, List<Candle>> input, Instant snapshotAt) {
        List<TimeframeEvidence> evidence = TIMEFRAMES.stream()
                .map(tf -> analyzeTimeframe(tf, input.getOrDefault(tf, List.of()), snapshotAt)).toList();
        int coverage = (int) Math.round(evidence.stream()
                .mapToDouble(e -> e.coveragePercent() * e.weight() / 100.0).sum());
        // All three horizons are required; missing horizons must not become neutral or be reweighted away.
        boolean available = evidence.stream().allMatch(e -> e.score() != null);
        Integer score = available ? (int) Math.round(evidence.stream()
                .mapToDouble(e -> e.score() * e.weight() / 100.0).sum()) : null;
        String state = classify(score);
        String quality = !available ? "INSUFFICIENT_DATA" : coverage < 100 ? "PARTIAL" : "READY";
        String summary = !available ? "필수 주기의 데이터 부족·지연·누락으로 방향 조건 판단을 보류합니다. 점수는 움직임 크기나 상승 확률이 아닙니다."
                : "4시간·일·주 마감된 캔들의 상승·하락 방향 조건을 합산한 점수입니다. 움직임 크기·상승 확률·종합 시장 국면이 아니며, 실제 변화 크기와 자료 충분성은 별도로 확인합니다."
                    + (coverage < 100 ? " 일부 보조 근거가 부족합니다." : "");
        return new TrendStateResult(snapshotAt, RULE_VERSION, "CLOSED_ONLY", state, score,
                quality, coverage, summary, evidence);
    }

    private TimeframeEvidence analyzeTimeframe(String timeframe, List<Candle> input, Instant now) {
        Duration period = PERIODS.get(timeframe);
        List<Candle> observed = input.stream().filter(c -> !c.receivedAt().isAfter(now)
                && !c.bar().openTime().isAfter(now)).sorted(Comparator.comparing(c -> c.bar().openTime())).toList();
        int excluded = (int) observed.stream().filter(c -> !c.closed() || c.closeTime().isAfter(now)).count();
        List<Candle> closed = observed.stream().filter(c -> c.closed() && !c.closeTime().isAfter(now)).toList();
        closed = closed.subList(Math.max(0, closed.size() - 250), closed.size());
        List<String> warnings = new ArrayList<>();
        if (excluded > 0) warnings.add("진행 중이거나 마감 시각이 아직 지나지 않은 캔들 " + excluded + "개 제외 · 마감된 캔들만 분석");
        Instant asOf = closed.isEmpty() ? null : closed.getLast().closeTime();
        Instant receivedAt = closed.stream().map(Candle::receivedAt).max(Comparator.naturalOrder()).orElse(null);
        String status = "READY";
        if (closed.size() < 200) {
            status = "INSUFFICIENT_DATA";
            warnings.add("MA200에 마감된 캔들 200개 필요 · 현재 " + closed.size() + "개");
        }
        // A closed-bar result stays current until the next close plus the REST reconciliation grace period.
        if (asOf != null && now.isAfter(asOf.plus(period).plus(Duration.ofMinutes(30)))) {
            status = "STALE";
            warnings.add("다음 캔들 마감 시각에서 30분이 지나도록 마감된 캔들이 갱신되지 않음");
        }
        for (int i = 1; i < closed.size(); i++) {
            if (!closed.get(i - 1).bar().openTime().plus(period).equals(closed.get(i).bar().openTime())) {
                status = "GAPPED";
                warnings.add("계산 구간에 누락 또는 중복 봉이 있어 판단 보류");
                break;
            }
        }
        if (!status.equals("READY")) return new TimeframeEvidence(timeframe, WEIGHTS.get(timeframe),
                asOf, receivedAt, closed.isEmpty() ? null : closed.getLast().bar().close(),
                closed.size(), excluded, status, "INSUFFICIENT_DATA", null, 0,
                List.of(), List.copyOf(warnings), MovementEvidence.unavailable(status, MOVEMENT_LOOKBACK_BARS,
                        null, asOf, "마감된 캔들의 데이터 부족·지연·누락으로 실제 변화 크기 계산도 보류합니다. 누락 값을 0으로 추정하지 않습니다."));

        List<PriceBar> bars = closed.stream().map(Candle::bar).toList();
        List<BigDecimal> closes = bars.stream().map(PriceBar::close).toList();
        BigDecimal price = closes.getLast(), ma20 = sma(closes, 20, 0), ma60 = sma(closes, 60, 0);
        BigDecimal ma120 = sma(closes, 120, 0), ma200 = sma(closes, 200, 0);
        BigDecimal slope = ratioChange(sma(closes, 120, 10), ma120);
        List<Contribution> parts = new ArrayList<>();
        parts.add(comparison("price-ma200", "가격 / MA200", price, ma200, 9));
        parts.add(comparison("price-ma120", "가격 / MA120", price, ma120, 7));
        parts.add(comparison("ma120-ma200", "MA120 / MA200", ma120, ma200, 6));
        parts.add(comparison("ma20-ma60", "MA20 / MA60", ma20, ma60, 3));
        parts.add(part("ma120-slope", "MA120 기울기", slope == null ? null : slope.signum() * 5,
                5, slope, "%", "10개 봉 전 MA120 대비 변화율 · 상승 +5 / 하락 −5 / 동일 0"));
        parts.add(structure(closed));
        int directionalPoints = parts.stream().filter(p -> p.points() != null).mapToInt(Contribution::points).sum();

        List<BigDecimal> volumes = bars.stream().map(PriceBar::volume).toList();
        BigDecimal volumeRatio = divide(volumes.getLast(), sma(volumes, 20, 1));
        Integer volumePoints = volumeRatio == null ? null : 0;
        if (volumeRatio != null && volumeRatio.compareTo(new BigDecimal("1.2")) >= 0)
            volumePoints = price.compareTo(closes.get(closes.size() - 2)) * 5;
        else if (volumeRatio != null && volumeRatio.compareTo(new BigDecimal("0.8")) <= 0)
            volumePoints = -Integer.signum(directionalPoints) * Math.min(5, Math.abs(directionalPoints));
        parts.add(part("volume", "거래량 확인", volumePoints, 5, volumeRatio, "배",
                "최근 마감된 캔들의 거래량 / 직전 20봉 평균: 1.2배 이상이면 종가 방향 ±5, 0.8배 이하면 추세를 중립 쪽으로 최대 5점 조정"));

        BigDecimal atr = indicators.calculate(bars).atr14();
        BigDecimal previousAtr = indicators.calculate(bars.subList(0, bars.size() - 20)).atr14();
        BigDecimal atrRatio = divide(atr, previousAtr);
        int beforeAtr = directionalPoints + (volumePoints == null ? 0 : volumePoints);
        Integer atrPoints = atrRatio == null ? null : atrRatio.compareTo(new BigDecimal("1.5")) >= 0
                ? -Integer.signum(beforeAtr) * Math.min(5, Math.abs(beforeAtr)) : 0;
        parts.add(part("atr", "ATR 변동성 조정", atrPoints, 5, atrRatio, "배",
                "Wilder ATR14 / 20봉 전 ATR14: 1.5배 이상이면 중립 쪽으로 최대 5점 조정 · 변동성 자체는 상승/하락 근거가 아님"));
        if (atrRatio != null && atrRatio.compareTo(new BigDecimal("1.5")) >= 0) warnings.add("ATR 급증 · 변동성 확대");
        for (Contribution p : parts) if (p.points() == null) warnings.add(p.label() + " 근거 부족 · 가감하지 않음");
        int score = Math.clamp(50 + parts.stream().filter(p -> p.points() != null).mapToInt(Contribution::points).sum(), 0, 100);
        int coverage = parts.stream().filter(p -> p.points() != null).mapToInt(Contribution::maximumPoints).sum() * 2;
        return new TimeframeEvidence(timeframe, WEIGHTS.get(timeframe), asOf, receivedAt, price, bars.size(), excluded,
                coverage < 100 ? "PARTIAL" : "READY", classify(score), score, coverage, List.copyOf(parts), List.copyOf(warnings),
                movement(closed, closes, ma120, atr));
    }

    private MovementEvidence movement(List<Candle> closed, List<BigDecimal> closes, BigDecimal ma120, BigDecimal atr) {
        int previousIndex = closes.size() - 1 - MOVEMENT_LOOKBACK_BARS;
        BigDecimal previousMa120 = sma(closes, 120, MOVEMENT_LOOKBACK_BARS);
        BigDecimal closeChange = ratioChange(closes.get(previousIndex), closes.getLast());
        BigDecimal maChange = ratioChange(previousMa120, ma120);
        BigDecimal normalizedSlope = previousMa120 == null || ma120 == null || atr == null ? null
                : divide(ma120.subtract(previousMa120, MC), atr.multiply(BigDecimal.valueOf(MOVEMENT_LOOKBACK_BARS), MC));
        boolean complete = closeChange != null && maChange != null && normalizedSlope != null;
        String explanation = "마감된 캔들 기준으로 같은 주기의 10개 캔들 전 대비 종가 변화율과 MA120 변화율입니다. "
                + "변동성 대비 기울기 = (현재 MA120 − 10봉 전 MA120) / (10 × 현재 Wilder ATR14)이며, "
                + "봉당 이동평균 변화가 현재 변동성의 몇 배인지 설명합니다. 모두 점수·분류에 반영하지 않는 참고값이며 주기가 다르면 경과 시간도 다릅니다.";
        if (!complete) explanation += atr != null && atr.signum() == 0
                ? " ATR14가 0이어서 변동성 대비 기울기만 계산할 수 없습니다. 종가·MA120 변화율과 ATR 0은 유효합니다."
                : " 기준값이 없거나 0 이하인 계산은 제공하지 않으며, 누락 값을 0으로 추정하지 않습니다.";
        return new MovementEvidence(complete ? "READY" : "PARTIAL", MOVEMENT_LOOKBACK_BARS,
                closed.get(previousIndex).closeTime(), closed.getLast().closeTime(), raw(closeChange), raw(maChange),
                raw(normalizedSlope), raw(atr), explanation);
    }

    private BigDecimal raw(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros();
    }

    private Contribution structure(List<Candle> candles) {
        List<Candle> highs = new ArrayList<>(), lows = new ArrayList<>();
        // Only the most recent 60 bars describe current structure. Two closed neighbors on each side are required.
        int start = Math.max(2, candles.size() - 60);
        for (int i = start; i < candles.size() - 2; i++) {
            PriceBar candidate = candles.get(i).bar();
            boolean high = true, low = true;
            for (int j = i - 2; j <= i + 2; j++) if (j != i) {
                high &= candidate.high().compareTo(candles.get(j).bar().high()) > 0;
                low &= candidate.low().compareTo(candles.get(j).bar().low()) < 0;
            }
            if (high) highs.add(candles.get(i));
            if (low) lows.add(candles.get(i));
        }
        if (highs.size() < 2 || lows.size() < 2) return part("structure", "고점·저점 구조", null, 10, null, "",
                "최근 60봉에서 좌우 각각 2개의 마감된 캔들로 확인된 고점·저점이 각각 2개 필요");
        int highDirection = highs.getLast().bar().high().compareTo(highs.get(highs.size() - 2).bar().high());
        int lowDirection = lows.getLast().bar().low().compareTo(lows.get(lows.size() - 2).bar().low());
        int points = highDirection > 0 && lowDirection > 0 ? 10 : highDirection < 0 && lowDirection < 0 ? -10 : 0;
        String detail = points > 0 ? "고점·저점이 함께 상승 +10" : points < 0 ? "고점·저점이 함께 하락 −10" : "고점·저점 방향 혼재 또는 동일 0";
        return part("structure", "고점·저점 구조", points, 10, null, "", detail
                + " · 고점 " + highs.get(highs.size() - 2).bar().high().stripTrailingZeros().toPlainString()
                + " → " + highs.getLast().bar().high().stripTrailingZeros().toPlainString()
                + " / 저점 " + lows.get(lows.size() - 2).bar().low().stripTrailingZeros().toPlainString()
                + " → " + lows.getLast().bar().low().stripTrailingZeros().toPlainString()
                + " · 최근 고점 확정 " + candles.get(candles.indexOf(highs.getLast()) + 2).closeTime()
                + " / 최근 저점 확정 " + candles.get(candles.indexOf(lows.getLast()) + 2).closeTime());
    }

    private Contribution comparison(String id, String label, BigDecimal left, BigDecimal right, int points) {
        Integer contribution = left == null || right == null ? null : left.compareTo(right) * points;
        return part(id, label, contribution, points, right, "가격", "비교값 "
                + displayPrice(left) + " / 기준값 " + displayPrice(right)
                + " · 위 +" + points + " / 아래 −" + points + " / 동일 0");
    }

    private String displayPrice(BigDecimal value) {
        if (value == null) return "부족";
        if (value.signum() != 0 && value.abs().compareTo(BigDecimal.ONE) < 0)
            return value.round(new MathContext(6, RoundingMode.HALF_UP)).stripTrailingZeros().toPlainString();
        return value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private Contribution part(String id, String label, Integer points, int max, BigDecimal value, String unit, String explanation) {
        // The evidence value is display data, not an input to directional points. Do not turn a nonzero low-priced asset into 0.
        BigDecimal shown = value == null ? null : "가격".equals(unit) && value.signum() != 0 && value.abs().compareTo(BigDecimal.ONE) < 0
                ? value.stripTrailingZeros() : value.setScale(8, RoundingMode.HALF_UP).stripTrailingZeros();
        return new Contribution(id, label, points, max, value == null ? null
                : shown, unit, explanation);
    }

    private BigDecimal sma(List<BigDecimal> values, int period, int offset) {
        int end = values.size() - offset;
        if (end < period) return null;
        BigDecimal sum = BigDecimal.ZERO;
        for (int i = end - period; i < end; i++) sum = sum.add(values.get(i), MC);
        return sum.divide(BigDecimal.valueOf(period), MC);
    }

    private BigDecimal divide(BigDecimal value, BigDecimal divisor) {
        return value == null || divisor == null || divisor.signum() <= 0 ? null : value.divide(divisor, MC);
    }

    private BigDecimal ratioChange(BigDecimal previous, BigDecimal current) {
        BigDecimal ratio = divide(current, previous);
        return ratio == null ? null : ratio.subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
    }

    static String classify(Integer score) {
        if (score == null) return "INSUFFICIENT_DATA";
        if (score >= 80) return "STRONG_UPTREND";
        if (score >= 60) return "UPTREND";
        if (score >= 40) return "SIDEWAYS";
        if (score >= 20) return "DOWNTREND";
        return "STRONG_DOWNTREND";
    }
}
