package com.bitcoinwatch.market.history;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Point;

/** Descriptive experimental rules. Never used as trading probabilities or Regime weights. */
public final class IndicatorPathEngine {
    public static final String VERSION = "indicator-path-v0.2-experimental";
    public static final String MARKET_VERSION = "market-structure-path-v0.1-experimental";
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    public record Path(String status, String policyVersion, String interval, String stepUnit,
            BigDecimal latestStep, BigDecimal typicalStep, BigDecimal magnitudeRatio, BigDecimal noiseBand,
            String direction, int consecutiveSteps, String transition, int precedingSteps,
            int baselineSamples, Instant baselineFrom, Instant baselineTo, Instant from, Instant to,
            List<String> evidenceIds, String explanation) { }
    public Path analyze(String metric, List<Point> input, String quality, boolean continuous) {
        if (!"READY".equals(quality)) return missing("CURRENT_UNAVAILABLE", "현재 자료가 정상 근거가 아니므로 강도·지속성 해석을 보류해요.");
        if (!continuous) return missing("IRREGULAR_HISTORY", "시장 비중·규모는 불규칙 수집 이력이므로 연속 추세를 분류하지 않아요. 기간별 증감만 참고해요.");
        boolean oi = metric.equals("OPEN_INTEREST_BTC"), funding = metric.equals("FUNDING_RATE");
        if (funding && input.stream().anyMatch(p -> p.fundingIntervalHours() == null))
            return missing("UNVERIFIED_INTERVAL", "검증된 Funding 주기 없이 환산한 값으로 지속성·전환을 해석하지 않아요.");
        var sorted = input.stream().sorted(Comparator.comparing(Point::at)).toList();
        int needed = oi ? 253 : 22; // 21 hourly changes require 252 complete five-minute intervals.
        if (sorted.size() < needed) return missing("INSUFFICIENT_HISTORY", "최근 변화 1회와 그 이전 20회 변동폭을 비교할 이력이 부족해요.");
        var raw = sorted.subList(sorted.size() - needed, sorted.size());
        Duration maxGap = oi ? Duration.ofMinutes(5) : funding ? Duration.ofHours(24).plusSeconds(1)
                : List.of("VIX", "YIELD_10Y").contains(metric) ? Duration.ofDays(4) : Duration.ofDays(1);
        for (int i = 1; i < raw.size(); i++) {
            Duration gap = Duration.between(raw.get(i - 1).at(), raw.get(i).at());
            if (gap.isZero() || gap.isNegative() || gap.compareTo(maxGap) > 0 || oi && !gap.equals(maxGap)
                    || funding && !com.bitcoinwatch.market.derivatives.FundingIntervalPolicy.matchesInterval(
                            raw.get(i - 1).at(), raw.get(i).at(), raw.get(i).fundingIntervalHours()))
                return missing("GAPPED_HISTORY", "변동폭 기준 구간에 누락·중복 관측이 있어 지속성과 전환을 보류해요.");
        }
        List<Point> points = new ArrayList<>();
        if (oi) for (int i = 0; i < raw.size(); i += 12) points.add(raw.get(i));
        else points.addAll(raw);
        String interval = oi ? "1시간" : funding ? "확정 정산 1회(8시간 환산값)" : "일별 관측 1회";
        return calculate(metric, points, raw.stream().flatMap(p -> p.dependencies().stream()).distinct().toList(), interval, VERSION);
    }
    public Path analyzeMarket(String metric, List<Point> input, String quality) {
        if (!List.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H").contains(metric))
            throw new IllegalArgumentException("Not a market-structure metric");
        if (!"READY".equals(quality)) return marketMissing("CURRENT_UNAVAILABLE", "현재 자료가 지연·미확인이어서 시간별 흐름 비교를 보류해요.");
        if (input.isEmpty()) return marketMissing("ANCHOR_UNAVAILABLE", "화면의 현재값과 일치하는 저장 관측을 확인하지 못했어요.");
        if (MarketStructureHistory.duplicateTimes(input)) return marketMissing("DUPLICATE_HISTORY", "같은 시각의 관측이 중복되어 시간별 표본을 선택하지 않아요.");
        var sorted = input.stream().sorted(Comparator.comparing(Point::at)).toList();
        var current = sorted.getLast();
        var hourly = new ArrayList<Point>();
        for (int i = 21; i >= 0; i--) {
            var target = current.at().minus(Duration.ofHours(i));
            var point = MarketStructureHistory.baseline(sorted, target);
            if (point != null) hourly.add(point);
        }
        if (hourly.size() != 22 || hourly.stream().map(Point::evidenceId).distinct().count() != 22)
            return marketMissing("HOURLY_HISTORY_INCOMPLETE", "최근21시간의 시간별 기준22개 중 " + hourly.size() + "개를 확보했어요. "
                    + "각 기준 이전45분 이내의 실제 관측이 모두 있어야 흐름을 계산해요. 수집 전·중단·지연으로 빈 시간대는 복제/보간하지 않아요. "
                    + "1시간·4시간 등 양끝 비교가 가능해도 연속 흐름은 별도로 대기할 수 있어요.");
        return calculate(metric, hourly, hourly.stream().flatMap(p -> p.dependencies().stream()).distinct().toList(), "1시간별 대표 관측", MARKET_VERSION);
    }
    private static Path marketMissing(String status, String explanation) {
        return new Path(status, MARKET_VERSION, "1시간별 대표 관측", "", null, null, null, null, "UNKNOWN", 0, "UNKNOWN", 0, 0,
                null, null, null, null, List.of(), explanation);
    }
    private Path calculate(String metric, List<Point> points, List<String> evidence, String interval, String version) {
        boolean relative = List.of("OPEN_INTEREST_BTC", "ACTIVE_ADDRESSES", "TRANSACTIONS", "MARKET_CAP", "VOLUME_24H").contains(metric);
        String unit = relative ? "%" : metric.equals("YIELD_10Y") ? "bp" : List.of("FUNDING_RATE", "BTC_DOMINANCE", "ETH_DOMINANCE").contains(metric) ? "%p" : metric.equals("MVRV") ? "배" : "포인트";
        var steps = new ArrayList<BigDecimal>();
        for (int i = 1; i < points.size(); i++) {
            BigDecimal before = points.get(i-1).value(), after = points.get(i).value();
            if (relative && before.signum() <= 0) return version.equals(MARKET_VERSION)
                    ? marketMissing("INVALID_BASELINE", "변화율 기준값이 0 이하이므로 강도를 계산하지 않아요.")
                    : missing("INVALID_BASELINE", "변화율 기준값이 0 이하이므로 강도를 계산하지 않아요.");
            BigDecimal step = after.subtract(before, MC);
            if (relative) step = step.divide(before, MC).multiply(HUNDRED);
            else if (metric.equals("YIELD_10Y")) step = step.multiply(HUNDRED);
            steps.add(step);
        }
        var reference = steps.subList(0, 20).stream().map(BigDecimal::abs).sorted().toList();
        BigDecimal typical = reference.get(9).add(reference.get(10)).divide(BigDecimal.valueOf(2), MC);
        BigDecimal latest = steps.getLast();
        if (typical.signum() == 0) return new Path("FLAT_BASELINE", version, interval, unit, latest, typical, null, null,
                "UNKNOWN", 0, "UNKNOWN", 0, 20, points.getFirst().at(), points.get(20).at(), points.get(20).at(), points.getLast().at(), evidence,
                "기준 변동폭의 중앙값이 0이라 배수와 전환 기준을 만들지 않아요. 변화가 없거나 안전하다는 뜻은 아니에요.");
        BigDecimal band = typical.multiply(new BigDecimal("0.25"));
        BigDecimal ratio = latest.abs().divide(typical, MC);
        var recent = steps.subList(steps.size() - 10, steps.size());
        int sign = direction(latest, band), run = 0, preceding = 0;
        if (sign != 0) {
            for (int i = recent.size()-1; i >= 0 && direction(recent.get(i), band) == sign; i--) run++;
            for (int i = recent.size()-1-run; i >= 0 && direction(recent.get(i), band) == -sign; i--) preceding++;
        }
        String transition = sign == 0 ? "NO_CLEAR_MOVE" : preceding >= 3 ? run >= 3 ? "REVERSAL_RULE_MET" : "REVERSAL_CANDIDATE" : "NO_CONFIRMED_REVERSAL";
        return new Path("READY", version, interval, unit, latest, typical, ratio, band, sign > 0 ? "UP" : sign < 0 ? "DOWN" : "WITHIN_BAND",
                run, transition, preceding, 20, points.getFirst().at(), points.get(20).at(), points.get(20).at(), points.getLast().at(), evidence,
                "최근 1회 변동폭을 직전 20회 절대 변동폭의 중앙값과 비교해요. 중앙값의 25% 이내는 방향을 분류하지 않고, 최근 10회 안에서 이전 방향 3회 뒤 반대 방향 3회가 이어지면 시범 전환 조건 충족으로 표시해요. 시장 추세 확정·예측 확률·매매 신호가 아니에요.");
    }
    private static int direction(BigDecimal value, BigDecimal band) { return value.abs().compareTo(band) <= 0 ? 0 : value.signum(); }
    public static Path missing(String status, String explanation) {
        return new Path(status, VERSION, "", "", null, null, null, null, "UNKNOWN", 0, "UNKNOWN", 0, 0,
                null, null, null, null, List.of(), explanation);
    }
}
