package com.bitcoinwatch.analysis.regime;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.*;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.DerivativesContext.ProviderContext;
import com.bitcoinwatch.market.derivatives.DerivativesContext.RiskSignal;
import com.bitcoinwatch.market.environment.EnvironmentContext.Metric;

/** Composes independent axes; never adds the same price evidence to a second directional score. */
@Component
public class CompositeRegimeEngine {
    public static final String VERSION = "composite-regime-v1.2";
    private static final Map<String, Duration> TREND_PERIODS = Map.of("4h", Duration.ofHours(4), "1d", Duration.ofDays(1), "1w", Duration.ofDays(7));

    public CompositeRegimeContext analyze(Inputs input) {
        Instant at = input.capturedAt();
        if (!"BINANCE_SPOT:BTCUSDT".equals(input.market()) || input.historicalReplayEligible()
                || !at.equals(input.trend().asOf()) || !at.equals(input.derivatives().asOf()) || !at.equals(input.environment().asOf()))
            throw new IllegalArgumentException("Composite requires a single live evaluation time and canonical BTC market");
        var trend = input.trend();
        boolean trendReady = usableTrend(trend, at);
        String direction = trendReady ? trend.state() : "INSUFFICIENT_DATA";
        List<ProviderContext> derivatives = List.of("BINANCE_FUTURES", "BYBIT").stream()
                .map(id -> input.derivatives().providers().stream().filter(p -> p.provider().equals(id)).toList())
                .filter(list -> list.size() == 1).map(List::getFirst).filter(p -> usableDerivative(p, at)).toList();
        var rawMetrics = input.environment().domains().stream().flatMap(d -> d.metrics().stream()).toList();
        List<Metric> macro = metrics(rawMetrics, List.of("VIX", "YIELD_10Y"), at);
        List<Metric> crypto = metrics(rawMetrics, List.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H"), at);
        List<Metric> onchain = metrics(rawMetrics, List.of("MVRV", "ACTIVE_ADDRESSES", "TRANSACTIONS"), at);

        List<Reason> riskReasons = new ArrayList<>();
        int severity = 0;
        for (var provider : derivatives) {
            boolean priceReady = usablePriceOi(provider, at), fundingReady = usableFunding(provider, at);
            riskReasons.add(new Reason("DERIVATIVES:" + provider.provider() + ":price-oi", provider.provider() + ": 가격·OI "
                    + (priceReady ? derivativeLabel(provider.priceOiState()) : "판단 보류")));
            riskReasons.add(new Reason("DERIVATIVES:" + provider.provider() + ":funding-quality", provider.provider() + ": Funding "
                    + (fundingReady ? "원천 정산 주기·연속 관측 확인" : "정산 주기/자료 미확인 · 환산·경고 판단 보류")));
            // Keep every independent explanation, but never sum correlated risk flags.
            Set<String> seen = new java.util.HashSet<>();
            for (var signal : provider.riskSignals()) {
                int level = validatedRiskLevel(provider, signal, at);
                if (level == 0 || !seen.add(signal.code())) continue;
                severity = Math.max(severity, level);
                riskReasons.add(new Reason("DERIVATIVES:" + provider.provider() + ":" + signal.code(), provider.provider() + ": "
                        + derivativeLabel(signal.code()) + (level == 2 ? " → 위험 높음" : " → 위험 주의")));
            }
        }
        List<Reason> macroReasons = new ArrayList<>();
        for (var metric : macro) {
            int level = metric.id().equals("VIX") ? metric.value().compareTo(BigDecimal.valueOf(30)) >= 0 ? 2
                    : metric.value().compareTo(BigDecimal.valueOf(20)) >= 0 ? 1 : 0
                    : metric.value().compareTo(new BigDecimal("4.5")) >= 0 ? 1 : 0;
            severity = Math.max(severity, level);
            macroReasons.add(new Reason("MACRO:" + metric.id(), metric.label() + " " + metric.value().stripTrailingZeros().toPlainString()
                    + " " + metric.unit() + (level == 2 ? " → 위험 높음" : level == 1 ? " → 위험 주의" : " → 추가 위험 상향 없음")));
        }
        int derivativeCoverage = derivatives.stream().mapToInt(p -> (usablePriceOi(p, at) ? 25 : 0) + (usableFunding(p, at) ? 25 : 0)).sum();
        boolean anyRisk = derivativeCoverage > 0 || !macro.isEmpty();
        boolean incompleteRisk = derivativeCoverage < 100 || macro.size() < 2;
        String risk = !anyRisk ? "UNKNOWN" : severity == 2 ? "HIGH" : severity == 1 ? "CAUTION"
                : incompleteRisk ? "PARTIAL_UNKNOWN" : "NO_ELEVATED_FLAG";
        Metric mvrv = onchain.stream().filter(m -> m.id().equals("MVRV")).findFirst().orElse(null);
        String cycle = mvrv == null ? "UNKNOWN" : mvrv.value().compareTo(BigDecimal.ONE) < 0 ? "BELOW_REALIZED_VALUE"
                : mvrv.value().compareTo(BigDecimal.valueOf(3)) >= 0 ? "VALUATION_GAP_HIGH" : "MVRV_1_TO_3";
        List<Reason> trendReasons = trend.timeframes().stream().map(t -> new Reason("TREND:" + t.timeframe(),
                t.timeframe() + " " + t.weight() + "% 반영 · " + (t.score() == null ? "판단 보류" : "방향 점수 " + t.score() + "점") + " · " + t.status())).toList();
        List<Area> areas = List.of(
                new Area("TREND", "가격 추세", "DIRECTION", trendReady ? trend.quality() : "INSUFFICIENT_DATA", trendReady ? trend.coveragePercent() : 0,
                        directionLabel(direction) + " · 4시간/일/주 마감된 캔들의 조건 우세 · 변화 크기·성공확률 아님", trendReasons),
                new Area("DERIVATIVES", "파생환경", "RISK", quality(derivativeCoverage, 100), derivativeCoverage,
                        derivatives.isEmpty() ? "유효한 거래소 자료 없음" : "Funding·OI 위험만 반영, 가격 방향 점수에 중복 가산하지 않음", List.copyOf(riskReasons)),
                new Area("MACRO", "거시경제", "RISK", quality(macro.size(), 2), macro.size() * 50,
                        "VIX 20/30 · 미국 10년물 4.5% 기준으로 위험 경고", List.copyOf(macroReasons)),
                new Area("CRYPTO", "시장 구조", "CONTEXT_ONLY", quality(crypto.size(), 4), crypto.size() * 25,
                        "시장 비중·규모를 관측하며 단일 관측으로 자금 유입/방향을 추정하지 않음", metricReasons(crypto)),
                new Area("ONCHAIN", "온체인", "CYCLE_CONTEXT", quality(onchain.size(), 3), onchain.size() * 100 / 3,
                        cycleLabel(cycle) + " · 가격 방향 점수에 합산하지 않음", metricReasons(onchain)));
        int coverage = areas.stream().mapToInt(Area::coveragePercent).sum() / 5;
        String quality = !trendReady ? "INSUFFICIENT_DATA" : areas.stream().allMatch(a -> a.quality().equals("READY")) ? "READY" : "PARTIAL";
        List<String> conflicts = new ArrayList<>();
        if (direction.contains("UPTREND") && severity > 0) conflicts.add("상승 조건 우세와 위험 경고가 함께 관측됩니다. 위험을 이유로 방향을 임의 반전하지 않습니다.");
        if (direction.contains("DOWNTREND") && cycle.equals("BELOW_REALIZED_VALUE")) conflicts.add("하락 조건이 우세하지만 MVRV는 실현가치 아래입니다. 낮은 가치 지표만으로 바닥·반등을 확정하지 않습니다.");
        if (derivatives.stream().map(ProviderContext::state).distinct().count() > 1) conflicts.add("거래소별 파생 상태가 다릅니다. 평균으로 경고를 지우지 않고 관측된 가장 높은 위험을 표시합니다.");
        if (trendReady && trend.timeframes().stream().anyMatch(t -> t.state().contains("UPTREND"))
                && trend.timeframes().stream().anyMatch(t -> t.state().contains("DOWNTREND"))) conflicts.add("추세 주기 사이에 상승·하락 근거가 상충합니다. 주기별 점수와 반영 비중을 확인하세요.");
        List<String> warnings = new ArrayList<>(List.of(
                "초기 규칙 기반 환경 설명이며 투자 성능이 검증된 예측·매수/매도 신호가 아닙니다. Signal은 다음 단계입니다.",
                "확보율은 5개 영역의 가용 비율을 같은 비중으로 평균한 값입니다. 방향 가중치·분석 정확도·상승 확률이 아닙니다.",
                "방향 점수는 0이 하락 쪽, 50이 중립, 100이 상승 쪽인 초기 규칙 점수입니다. 조건별 가중치와 거래량·ATR 조정이 있으며 단순 일치 개수·변화 크기·성공확률이 아닙니다.",
                "관측 위험은 거시·파생 경고의 최대 수준입니다. 경고 미관측은 안전·저위험을 보장하지 않습니다.",
                "검색 관심도·ETF·실제 청산 데이터는 미연결이며 확보율 분모와 판단에서 제외합니다.",
                "관측 이력과 종합 Snapshot을 보존하지만 수집 이전의 원천 공개·수정 이력은 확인하지 못했습니다. 현재 수신값을 과거 시점에 소급 적용하지 않습니다.",
                "BTCUSDT 글로벌 시장 기준입니다. 원화 시세·차트 시간봉 선택으로 종합 결과가 바뀌지 않습니다."));
        if (!trendReady) warnings.add("필수 4시간·일·주 추세 데이터가 부족하거나 유효하지 않아 종합 방향 판단을 보류합니다. 다른 축은 참고 관측만 제공합니다.");
        if (incompleteRisk) warnings.add("거시·파생 위험 자료가 일부 부족합니다. Funding 등 미확인 근거를 정상 또는 경고 해제로 해석하지 마세요. 관측된 위험보다 실제 위험이 높을 수 있습니다.");
        String summary = directionLabel(direction) + " · " + riskLabel(risk)
                + (quality.equals("PARTIAL") ? " · 일부 데이터 부족" : quality.equals("INSUFFICIENT_DATA") ? " · 종합 판단 보류" : "");
        String snapshotId = UUID.nameUUIDFromBytes((VERSION + input).getBytes(StandardCharsets.UTF_8)).toString();
        return new CompositeRegimeContext(at, snapshotId, VERSION, input.market(), direction, risk, cycle, quality, coverage,
                quality.equals("READY") ? "FULL_EVIDENCE" : quality.equals("PARTIAL") ? "PARTIAL_EVIDENCE" : "INSUFFICIENT_EVIDENCE",
                summary, areas, List.copyOf(conflicts), List.copyOf(warnings), input);
    }

    public static boolean usableTrend(TrendStateResult trend, Instant at) {
        if (!Set.of("READY", "PARTIAL").contains(trend.quality()) || trend.score() == null || trend.score() < 0 || trend.score() > 100
                || !Set.of("STRONG_UPTREND", "UPTREND", "SIDEWAYS", "DOWNTREND", "STRONG_DOWNTREND").contains(trend.state())
                || trend.coveragePercent() < 0 || trend.coveragePercent() > 100 || !"CLOSED_ONLY".equals(trend.candlePolicy())) return false;
        for (var entry : TREND_PERIODS.entrySet()) {
            var list = trend.timeframes().stream().filter(t -> t.timeframe().equals(entry.getKey())).toList();
            if (list.size() != 1) return false;
            var t = list.getFirst();
            if (!Set.of("READY", "PARTIAL").contains(t.status()) || t.score() == null || t.candleCount() < 200
                    || !known(t.asOf(), at) || !known(t.receivedAt(), at)
                    || t.asOf().plus(entry.getValue()).plus(Duration.ofMinutes(30)).isBefore(at)) return false;
        }
        return true;
    }
    public static boolean usableDerivative(ProviderContext p, Instant at) {
        return usablePriceOi(p, at) || usableFunding(p, at);
    }
    public static boolean derivativeReceived(ProviderContext p, Instant at) {
        return Set.of("READY", "PARTIAL").contains(p.status()) && "BTCUSDT".equals(p.symbol())
                && known(p.receivedAt(), at) && !p.receivedAt().plus(Duration.ofMinutes(3)).isBefore(at) && p.metrics() != null;
    }
    public static boolean usablePriceOi(ProviderContext p, Instant at) {
        if (!derivativeReceived(p, at) || !"READY".equals(p.priceOiQuality())) return false;
        var m = p.metrics();
        return known(m.windowStart(), at) && known(m.windowEnd(), p.receivedAt())
                && m.windowStart().plus(Duration.ofHours(1)).equals(m.windowEnd())
                && !m.windowEnd().plus(Duration.ofMinutes(15)).isBefore(at)
                && m.priceChangePercent() != null && m.openInterestChangePercent() != null;
    }
    public static boolean usableFunding(ProviderContext p, Instant at) {
        if (!derivativeReceived(p, at) || !"READY".equals(p.fundingQuality())) return false;
        var m = p.metrics();
        return known(m.fundingAt(), p.receivedAt()) && m.fundingIntervalHours() != null && m.fundingIntervalHours().compareTo(BigDecimal.ONE) >= 0
                && m.fundingIntervalHours().compareTo(BigDecimal.valueOf(24)) <= 0
                && !m.fundingAt().plusSeconds(m.fundingIntervalHours().longValue() * 3600 + 1800).isBefore(at)
                && m.fundingRate8hPercent() != null;
    }
    public static int validatedRiskLevel(ProviderContext p, RiskSignal signal, Instant at) {
        if (!known(signal.observedAt(), p.receivedAt())) return 0;
        var m = p.metrics();
        boolean price = usablePriceOi(p, at), funding = usableFunding(p, at);
        return switch (signal.code()) {
            case "DELEVERAGING" -> price && m.priceChangePercent().abs().compareTo(new BigDecimal("0.5")) >= 0
                    && m.openInterestChangePercent().compareTo(BigDecimal.ONE.negate()) <= 0 ? 2 : 0;
            case "LONG_CROWDING" -> price && funding && m.priceChangePercent().compareTo(new BigDecimal("0.5")) >= 0
                    && m.openInterestChangePercent().compareTo(BigDecimal.ONE) >= 0 && m.fundingRate8hPercent().compareTo(new BigDecimal("0.03")) >= 0 ? 2 : 0;
            case "SHORT_CROWDING" -> price && funding && m.priceChangePercent().compareTo(new BigDecimal("-0.5")) <= 0
                    && m.openInterestChangePercent().compareTo(BigDecimal.ONE) >= 0 && m.fundingRate8hPercent().compareTo(new BigDecimal("-0.03")) <= 0 ? 2 : 0;
            case "POSITIVE_FUNDING_EXTREME" -> funding && m.fundingRate8hPercent().compareTo(new BigDecimal("0.03")) >= 0 ? 1 : 0;
            case "NEGATIVE_FUNDING_EXTREME" -> funding && m.fundingRate8hPercent().compareTo(new BigDecimal("-0.03")) <= 0 ? 1 : 0;
            default -> 0;
        };
    }
    private List<Metric> metrics(List<Metric> all, List<String> ids, Instant at) {
        return ids.stream().map(id -> all.stream().filter(m -> m.id().equals(id)).toList()).filter(matches -> matches.size() == 1)
                .map(List::getFirst).filter(m -> usableMetric(m, at)).toList();
    }
    public static boolean usableMetric(Metric m, Instant at) {
        boolean macro = Set.of("VIX", "YIELD_10Y").contains(m.id());
        boolean crypto = Set.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H").contains(m.id());
        boolean providerValid = switch (m.id()) {
            case "VIX" -> Set.of("CBOE", "FRED_VIX").contains(m.provider());
            case "YIELD_10Y" -> Set.of("US_TREASURY", "FRED_YIELD").contains(m.provider());
            default -> (crypto ? "COINGECKO" : "COINMETRICS").equals(m.provider());
        };
        return providerValid && m.status().equals("READY") && m.value() != null
                && known(m.receivedAt(), at) && known(m.periodStart(), m.periodEnd()) && known(m.periodEnd(), m.receivedAt())
                && !m.receivedAt().plus(Duration.ofHours(crypto ? 1 : 18)).isBefore(at)
                && !m.periodEnd().plus(Duration.ofHours(macro ? 168 : crypto ? 1 : 72)).isBefore(at);
    }
    public static boolean known(Instant observed, Instant at) { return observed != null && at != null && !observed.isAfter(at); }
    private String quality(int count, int total) { return count == 0 ? "INSUFFICIENT_DATA" : count == total ? "READY" : "PARTIAL"; }
    private List<Reason> metricReasons(List<Metric> metrics) { return metrics.stream().map(m -> new Reason("ENVIRONMENT:" + m.id(), m.label() + " "
            + m.value().stripTrailingZeros().toPlainString() + " " + m.unit() + " · " + m.interpretation())).toList(); }
    private String derivativeLabel(String state) { return switch (state) {
        case "LONG_CROWDING" -> "롱 쏠림 가능성"; case "SHORT_CROWDING" -> "숏 쏠림 가능성";
        case "DELEVERAGING" -> "포지션 축소 동반(실제 청산 여부 미확인)";
        case "POSITIVE_FUNDING_EXTREME" -> "양수 Funding 편향"; case "NEGATIVE_FUNDING_EXTREME" -> "음수 Funding 편향";
        case "BUILDUP_UP" -> "가격 상승·OI 증가"; case "BUILDUP_DOWN" -> "가격 하락·OI 증가"; default -> "뚜렷한 복합 패턴 없음";
    }; }
    private String directionLabel(String value) { return switch (value) {
        case "STRONG_UPTREND" -> "상승 조건 우세(높음)"; case "UPTREND" -> "상승 조건 우세"; case "SIDEWAYS" -> "중립·조건 혼재";
        case "DOWNTREND" -> "하락 조건 우세"; case "STRONG_DOWNTREND" -> "하락 조건 우세(높음)"; default -> "방향 판단 보류";
    }; }
    private String riskLabel(String value) { return switch (value) { case "HIGH" -> "관측 위험 높음"; case "CAUTION" -> "관측 위험 주의";
        case "NO_ELEVATED_FLAG" -> "추가 위험 경고 미관측"; case "PARTIAL_UNKNOWN" -> "일부 위험 자료 미확인"; default -> "위험 판단 자료 부족"; }; }
    private String cycleLabel(String value) { return switch (value) { case "BELOW_REALIZED_VALUE" -> "MVRV 1 미만 · 실현가치 아래";
        case "VALUATION_GAP_HIGH" -> "MVRV 3 이상 · 가치 괴리 확대"; case "MVRV_1_TO_3" -> "MVRV 1~3 구간"; default -> "가치 구간 판단 보류"; }; }
}
