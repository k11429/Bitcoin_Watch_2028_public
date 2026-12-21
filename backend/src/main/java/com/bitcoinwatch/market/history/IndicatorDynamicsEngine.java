package com.bitcoinwatch.market.history;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;

/** Observed changes, not new Regime weights or statistically validated trend predictions. */
public final class IndicatorDynamicsEngine {
    private static final MathContext MC = MathContext.DECIMAL128;
    public record Point(Instant at, BigDecimal value, String evidenceId, List<String> dependencies, BigDecimal fundingIntervalHours) {
        public Point(Instant at, BigDecimal value, String evidenceId) { this(at, value, evidenceId, List.of(evidenceId), null); }
        public Point(Instant at, BigDecimal value, String evidenceId, List<String> dependencies) { this(at, value, evidenceId, dependencies, null); }
    }
    public record Change(String window, String status, String direction, BigDecimal previous, BigDecimal current,
            BigDecimal difference, String differenceUnit, BigDecimal changePercent, Instant from, Instant to,
            int samples, int consecutiveChanges, String interpretation, List<String> evidenceIds) { }
    public Change compare(String metric, String label, List<Point> input, String window, int observationsBack,
            Duration duration, Duration tolerance, Duration maxGap, boolean requireContinuous, String quality) {
        var points = input.stream().sorted(Comparator.comparing(Point::at)).toList();
        if (!"READY".equals(quality)) return missing(window, "CURRENT_UNAVAILABLE", "현재 자료가 정상 근거가 아니므로 변화 해석을 보류해요.");
        if (points.size() < 2) return missing(window, "INSUFFICIENT_HISTORY", "비교 이력이 부족해요. 값이 그대로라는 뜻은 아니에요.");
        Point last = points.getLast();
        int baseIndex = observationsBack > 0 ? points.size() - 1 - observationsBack : -1;
        if (observationsBack == 0) {
            Instant target = last.at().minus(duration);
            long best = Long.MAX_VALUE;
            for (int i = 0; i < points.size() - 1; i++) {
                long error = Math.abs(Duration.between(target, points.get(i).at()).toMillis());
                if (error <= tolerance.toMillis() && error < best) { baseIndex = i; best = error; }
            }
        }
        if (baseIndex < 0) return missing(window, "INSUFFICIENT_HISTORY", "해당 비교 기간의 기준 관측이 아직 없어요.");
        var segment = points.subList(baseIndex, points.size());
        if (metric.equals("FUNDING_RATE") && segment.stream().anyMatch(p -> p.fundingIntervalHours() == null))
            return missing(window, "UNVERIFIED_INTERVAL", "Funding 주기 적용 근거가 없는 값은 변화 해석에 사용하지 않아요.");
        for (int i = 1; i < segment.size(); i++) {
            Duration gap = Duration.between(segment.get(i - 1).at(), segment.get(i).at());
            if (gap.isZero() || gap.isNegative() || requireContinuous && gap.compareTo(maxGap) > 0
                    || metric.equals("FUNDING_RATE") && !com.bitcoinwatch.market.derivatives.FundingIntervalPolicy.matchesInterval(
                            segment.get(i - 1).at(), segment.get(i).at(), segment.get(i).fundingIntervalHours()))
                return missing(window, "GAPPED_HISTORY", "비교 구간의 누락·중복 또는 관측 간격을 확인해야 해요.");
        }
        Point base = segment.getFirst();
        BigDecimal difference = last.value().subtract(base.value(), MC);
        int sign = difference.signum();
        String direction = sign > 0 ? "UP" : sign < 0 ? "DOWN" : "UNCHANGED";
        String unit = switch (metric) { case "YIELD_10Y" -> "bp"; case "BTC_DOMINANCE", "ETH_DOMINANCE", "FUNDING_RATE" -> "%p";
            case "MVRV" -> "배"; case "VIX" -> "포인트"; case "OPEN_INTEREST_BTC" -> "BTC";
            case "MARKET_CAP", "VOLUME_24H" -> "USD"; case "ACTIVE_ADDRESSES" -> "개/일"; case "TRANSACTIONS" -> "건/일"; default -> "원단위"; };
        if (metric.equals("YIELD_10Y")) difference = difference.multiply(BigDecimal.valueOf(100));
        BigDecimal percent = base.value().signum() > 0 && !List.of("YIELD_10Y", "BTC_DOMINANCE", "ETH_DOMINANCE", "FUNDING_RATE").contains(metric)
                ? last.value().divide(base.value(), MC).subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100)) : null;
        int consecutive = 0;
        if (requireContinuous && sign != 0) for (int i = segment.size() - 1; i > 0; i--) {
            if (segment.get(i).value().compareTo(segment.get(i - 1).value()) != sign) break;
            consecutive++;
        }
        String change = sign > 0 ? "증가" : sign < 0 ? "감소" : "동일";
        String interpretation = switch (metric) {
            case "VIX" -> "예상 변동성 " + change + " · 현재 수준과 함께 해석하며 BTC 가격 방향을 뜻하지 않아요.";
            case "YIELD_10Y" -> "10년물 금리 " + change + " · 금리 하락을 자동으로 호재로 해석하지 않아요.";
            case "MVRV" -> "시장가치/실현가치 비율 " + change + " · 과열 확대인지 회복인지는 현재 수준과 함께 봐요.";
            case "BTC_DOMINANCE", "ETH_DOMINANCE" -> "시장 비중 " + change + " · 가격 상승이나 순유입을 의미하지 않아요.";
            case "MARKET_CAP" -> "시장 규모 " + change + " · 증가액은 순유입액이 아니에요.";
            case "VOLUME_24H" -> "최근 24시간 거래 활동 " + change + " · 겹치는 관측을 합산하지 않아요.";
            case "FUNDING_RATE" -> funding(base.value(), last.value());
            case "OPEN_INTEREST_BTC" -> "미결제약정 수량 " + change + " · 가격·Funding과 함께 보며 실제 청산이나 롱/숏 유입을 확정하지 않아요.";
            default -> label + " " + change + " · 활동량 변화이며 가격 방향을 뜻하지 않아요.";
        };
        return new Change(window, "READY", direction, base.value(), last.value(), difference, unit, percent, base.at(), last.at(),
                segment.size(), consecutive, interpretation, segment.stream().flatMap(p -> p.dependencies().stream()).distinct().toList());
    }
    static String funding(BigDecimal before, BigDecimal now) {
        if (before.signum() != now.signum()) return "Funding 부호 전환/0 도달 · 호재·악재로 단정하지 않아요.";
        String side = now.signum() > 0 ? "양수" : now.signum() < 0 ? "음수" : "0";
        int magnitude = now.abs().compareTo(before.abs());
        return side + " 편향 " + (magnitude > 0 ? "확대" : magnitude < 0 ? "완화" : "유지") + " · 확정 정산의 8시간 환산값 비교예요.";
    }
    public static Change missing(String window, String status, String reason) {
        return new Change(window, status, "UNKNOWN", null, null, null, "", null, null, null, 0, 0, reason, List.of());
    }
}
