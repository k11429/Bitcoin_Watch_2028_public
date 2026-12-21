package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.bitcoinwatch.market.derivatives.DerivativesContext.Evidence;
import com.bitcoinwatch.market.derivatives.DerivativesContext.Metrics;
import com.bitcoinwatch.market.derivatives.DerivativesContext.ProviderContext;
import com.bitcoinwatch.market.derivatives.DerivativesContext.RiskSignal;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;
import org.springframework.stereotype.Component;

/** Deterministic environment analysis, deliberately independent of TrendStateEngine and Signal. */
@Component
public class DerivativesEngine {
    public static final String RULE_VERSION = "derivatives-v1.1";
    private static final MathContext MC = MathContext.DECIMAL128;
    private final FundingIntervalPolicy fundingPolicy = new FundingIntervalPolicy();
    public record Observation(boolean enabled, DerivativesSnapshot snapshot, Instant attemptedAt, String error) { }

    public DerivativesContext analyze(Map<String, Observation> observations, Instant now, Duration staleAfter) {
        List<ProviderContext> providers = List.of("BINANCE_FUTURES", "BYBIT").stream()
                .map(id -> analyzeProvider(id, observations.getOrDefault(id, new Observation(false, null, null, null)), now, staleAfter)).toList();
        List<ProviderContext> usable = providers.stream().filter(p -> p.status().equals("READY") || p.status().equals("PARTIAL")).toList();
        String state = usable.isEmpty() ? "INSUFFICIENT_DATA"
                : usable.stream().map(ProviderContext::state).distinct().count() == 1 ? usable.getFirst().state() : "MIXED";
        int coverage = providers.stream().mapToInt(p -> (p.priceOiQuality().equals("READY") ? 25 : 0) + (p.fundingQuality().equals("READY") ? 25 : 0)).sum();
        String quality = usable.isEmpty() ? "INSUFFICIENT_DATA" : coverage == 100 ? "READY" : "PARTIAL";
        String summary = usable.isEmpty() ? "신선한 필수 근거가 없어 파생환경 판단을 보류합니다."
                : quality.equals("PARTIAL") ? "일부 근거의 부분 분석입니다. 가격·OI와 Funding의 품질 및 보류 사유를 각각 확인하세요."
                : state.equals("MIXED") ? "거래소별 파생환경 근거가 서로 다릅니다."
                : "두 거래소의 파생환경을 확인했습니다. 종합 Regime의 위험 경고에 사용하며 추세 방향 점수에는 합산하지 않습니다.";
        return new DerivativesContext(now, RULE_VERSION, state, quality, coverage, summary, providers);
    }

    private ProviderContext analyzeProvider(String id, Observation observation, Instant now, Duration staleAfter) {
        DerivativesSnapshot snapshot = observation.snapshot();
        List<String> warnings = new ArrayList<>();
        if (!observation.enabled()) return empty(id, observation, "DISABLED", "수집 비활성화");
        if (snapshot == null) return empty(id, observation, observation.error() == null ? "WAITING" : "ERROR",
                observation.error() == null ? "첫 수집 대기" : observation.error());
        if (!snapshot.provider().equals(id)) return empty(id, observation, "ERROR", "공급자 식별 불일치");
        Instant knownAt = snapshot.receivedAt().isBefore(now) ? snapshot.receivedAt() : now;
        List<Point> funding = available(snapshot.funding(), knownAt), oi = available(snapshot.openInterestBtc(), knownAt);
        Point latestOi = oi.isEmpty() ? null : oi.getLast();
        Instant end = latestOi == null ? null : latestOi.at();
        Instant start = end == null ? null : end.minus(Duration.ofHours(1));
        Point previousOi = at(oi, start), price = at(snapshot.pricesUsdt(), end), previousPrice = at(snapshot.pricesUsdt(), start);
        Point settled = funding.isEmpty() ? null : funding.getLast();
        var fundingCheck = fundingPolicy.evaluate(snapshot, now);
        BigDecimal interval = fundingCheck.intervalHours();
        BigDecimal ratePercent = settled == null ? null : settled.value().multiply(BigDecimal.valueOf(100));
        BigDecimal rate8h = fundingCheck.normalized8hPercent();
        BigDecimal oiChange = change(previousOi, latestOi), priceChange = change(previousPrice, price);
        Metrics metrics = new Metrics(start, end, number(price), number(latestOi),
                price == null || latestOi == null ? null : rounded(price.value().multiply(latestOi.value(), MC)),
                rounded(priceChange), rounded(oiChange), settled == null ? null : settled.at(),
                rounded(ratePercent), interval, rounded(rate8h));

        String priceOiQuality = "READY", fundingQuality = fundingCheck.status();
        if (latestOi == null || previousOi == null || priceChange == null || oiChange == null
                || latestOi.value().signum() <= 0 || price == null || price.value().signum() <= 0
                || oi.stream().map(Point::at).distinct().count() != oi.size()) {
            priceOiQuality = "INSUFFICIENT_DATA";
            warnings.add("같은 시각의 유효한 1시간 가격/OI 비교가 부족합니다.");
        }
        if (!fundingCheck.ready()) warnings.add("Funding 판단 보류 · " + fundingCheck.reason());
        if (snapshot.receivedAt().isAfter(now)) {
            priceOiQuality = "INSUFFICIENT_DATA";
            fundingQuality = "INSUFFICIENT_DATA";
            warnings.add("Snapshot 시점 이후에 수신한 데이터는 사용할 수 없습니다.");
        }
        if (end != null && end.plus(Duration.ofMinutes(15)).isBefore(now)) {
            priceOiQuality = "STALE";
            warnings.add("OI 기준시각 15분의 신선도 기준을 초과했습니다.");
        }
        if (snapshot.receivedAt().plus(staleAfter).isBefore(now)) {
            priceOiQuality = "STALE";
            fundingQuality = "STALE";
            warnings.add("수집 데이터의 신선도 기준을 초과했습니다.");
        }
        if (observation.error() != null) {
            priceOiQuality = "ERROR";
            fundingQuality = "ERROR";
            warnings.add(observation.error() + " · 표시 값은 마지막 성공 데이터이며 판단에서 제외합니다.");
        }
        if ("BYBIT_BOTH_SIDES_DIVIDED_BY_TWO".equals(snapshot.openInterestBasis()))
            warnings.add("Bybit 양측 OI를 2로 나눠 단측 BTC 수량으로 정규화했습니다.");
        warnings.add("Funding은 다음 회차 예상치가 아니라 최근 확정 정산 비율입니다.");
        warnings.add("Long/Short Ratio는 선택 지표로 이번 버전에서는 수집하지 않습니다.");
        boolean priceReady = priceOiQuality.equals("READY"), fundingReady = fundingQuality.equals("READY");
        String status = priceReady && fundingReady ? "READY" : priceReady || fundingReady ? "PARTIAL"
                : priceOiQuality.equals("ERROR") ? "ERROR" : priceOiQuality.equals("STALE") ? "STALE" : "INSUFFICIENT_DATA";
        String priceOiState = priceReady ? classifyPriceOi(priceChange, oiChange) : "INSUFFICIENT_DATA";
        String state = priceReady && fundingReady ? classify(priceChange, oiChange, rate8h)
                : priceReady ? priceOiState : fundingReady ? fundingState(rate8h) : "INSUFFICIENT_DATA";
        List<RiskSignal> signals = riskSignals(id, priceOiState, state, fundingReady ? rate8h : null,
                end, settled == null ? null : settled.at());
        List<Evidence> evidence = List.of(
                new Evidence(id + ":price-1h", "가격 변화 = (종료/시작 가격 − 1) × 100. OI와 같은 5분 경계의 선물 봉 시가를 사용합니다."),
                new Evidence(id + ":oi-1h", "OI 변화 = (종료/시작 BTC 수량 − 1) × 100. 명목금액의 가격 상승분을 OI 증가로 오인하지 않습니다."),
                new Evidence(id + ":funding-8h", "확정 Funding × 100 × 8 / 원천 주기(시간). 해당 구간의 메타데이터·연속 정산이 확인된 경우만 환산하며 다음 회차 예측이 아닙니다."),
                new Evidence(id + ":interpretation", interpretation(state)));
        return new ProviderContext(id, "BTCUSDT", status, state, snapshot.receivedAt(), observation.attemptedAt(),
                snapshot.source(), snapshot.openInterestBasis(), metrics, evidence, List.copyOf(warnings),
                priceOiState, priceOiQuality, fundingQuality, signals);
    }

    private ProviderContext empty(String id, Observation observation, String status, String warning) {
        return new ProviderContext(id, "BTCUSDT", status, "INSUFFICIENT_DATA", null, observation.attemptedAt(),
                null, null, null, List.of(), List.of(warning), "INSUFFICIENT_DATA", status, status, List.of());
    }

    static String classifyPriceOi(BigDecimal price, BigDecimal oi) {
        boolean up = price.compareTo(new BigDecimal("0.5")) >= 0;
        boolean down = price.compareTo(new BigDecimal("-0.5")) <= 0;
        if (oi.compareTo(BigDecimal.ONE.negate()) <= 0 && (up || down)) return "DELEVERAGING";
        if (oi.compareTo(BigDecimal.ONE) >= 0 && up) return "BUILDUP_UP";
        if (oi.compareTo(BigDecimal.ONE) >= 0 && down) return "BUILDUP_DOWN";
        return "NO_STRONG_PATTERN";
    }

    private static String fundingState(BigDecimal rate) {
        return rate.compareTo(new BigDecimal("0.03")) >= 0 ? "POSITIVE_FUNDING_EXTREME"
                : rate.compareTo(new BigDecimal("-0.03")) <= 0 ? "NEGATIVE_FUNDING_EXTREME" : "NO_STRONG_PATTERN";
    }

    private List<RiskSignal> riskSignals(String id, String priceOiState, String state, BigDecimal funding,
            Instant priceAt, Instant fundingAt) {
        List<RiskSignal> result = new ArrayList<>();
        if (priceOiState.equals("DELEVERAGING")) result.add(new RiskSignal(id + ":deleveraging", "DELEVERAGING", "HIGH", priceAt,
                List.of(id + ":price-1h", id + ":oi-1h")));
        if (state.equals("LONG_CROWDING") || state.equals("SHORT_CROWDING")) result.add(new RiskSignal(id + ":crowding", state, "HIGH", priceAt,
                List.of(id + ":price-1h", id + ":oi-1h", id + ":funding-8h")));
        if (funding != null && !fundingState(funding).equals("NO_STRONG_PATTERN")) result.add(new RiskSignal(id + ":funding-extreme", fundingState(funding),
                "CAUTION", fundingAt, List.of(id + ":funding-8h")));
        return List.copyOf(result);
    }

    static String classify(BigDecimal price, BigDecimal oi, BigDecimal funding8h) {
        boolean priceUp = price.compareTo(new BigDecimal("0.5")) >= 0;
        boolean priceDown = price.compareTo(new BigDecimal("-0.5")) <= 0;
        boolean oiUp = oi.compareTo(BigDecimal.ONE) >= 0;
        if (oi.compareTo(BigDecimal.ONE.negate()) <= 0 && (priceUp || priceDown)) return "DELEVERAGING";
        if (oiUp && priceUp && funding8h.compareTo(new BigDecimal("0.03")) >= 0) return "LONG_CROWDING";
        if (oiUp && priceDown && funding8h.compareTo(new BigDecimal("-0.03")) <= 0) return "SHORT_CROWDING";
        if (oiUp && priceUp) return "BUILDUP_UP";
        if (oiUp && priceDown) return "BUILDUP_DOWN";
        if (funding8h.compareTo(new BigDecimal("0.03")) >= 0) return "POSITIVE_FUNDING_EXTREME";
        if (funding8h.compareTo(new BigDecimal("-0.03")) <= 0) return "NEGATIVE_FUNDING_EXTREME";
        return "NO_STRONG_PATTERN";
    }

    private String interpretation(String state) {
        return switch (state) {
            case "LONG_CROWDING" -> "가격 +0.5% 이상·OI +1% 이상·확정 Funding +0.03%/8h 이상: 롱 쏠림 가능성. 실제 계정 포지션을 확인한 결과는 아닙니다.";
            case "SHORT_CROWDING" -> "가격 −0.5% 이하·OI +1% 이상·확정 Funding −0.03%/8h 이하: 숏 쏠림 가능성.";
            case "DELEVERAGING" -> "OI −1% 이하와 가격 변화 절댓값 0.5% 이상: 포지션 축소 동반. 청산과 자발적 종료는 이 데이터만으로 구별할 수 없습니다.";
            case "BUILDUP_UP" -> "가격 상승과 OI 증가가 동반됩니다. 신규 롱 유입을 확정하지 않습니다.";
            case "BUILDUP_DOWN" -> "가격 하락과 OI 증가가 동반됩니다. 신규 숏 유입을 확정하지 않습니다.";
            case "POSITIVE_FUNDING_EXTREME" -> "최근 확정 Funding의 양수 편향이 큽니다. 가격·OI 패턴과 독립적인 경고입니다.";
            case "NEGATIVE_FUNDING_EXTREME" -> "최근 확정 Funding의 음수 편향이 큽니다. 가격·OI 패턴과 독립적인 경고입니다.";
            case "NO_STRONG_PATTERN" -> "설정한 가격·OI·Funding 임계값에서 뚜렷한 패턴이 없습니다. 위험이 없다는 뜻은 아닙니다.";
            default -> "필수 데이터 품질 조건을 충족하지 못해 해석을 보류합니다.";
        };
    }

    private List<Point> available(List<Point> points, Instant now) {
        return points.stream().filter(p -> !p.at().isAfter(now)).sorted(java.util.Comparator.comparing(Point::at)).toList();
    }
    private Point at(List<Point> points, Instant at) {
        return at == null ? null : points.stream().filter(p -> p.at().equals(at)).findFirst().orElse(null);
    }
    private BigDecimal change(Point previous, Point current) {
        return previous == null || current == null || previous.value().signum() <= 0 ? null
                : current.value().divide(previous.value(), MC).subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
    }
    private BigDecimal number(Point point) { return point == null ? null : rounded(point.value()); }
    private BigDecimal rounded(BigDecimal value) {
        return value == null ? null : value.setScale(8, RoundingMode.HALF_UP).stripTrailingZeros();
    }
}
