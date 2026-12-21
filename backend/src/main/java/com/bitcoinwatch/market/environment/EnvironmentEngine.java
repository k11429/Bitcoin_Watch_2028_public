package com.bitcoinwatch.market.environment;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import com.bitcoinwatch.market.environment.EnvironmentContext.Domain;
import com.bitcoinwatch.market.environment.EnvironmentContext.Metric;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot.Point;

@Component
public class EnvironmentEngine {
    public record Observation(boolean enabled, EnvironmentSnapshot snapshot, Instant attemptedAt, String error) { }
    public EnvironmentContext analyze(Map<String, Observation> observations, Instant now, boolean marketKeyConfigured) {
        List<Metric> metrics = Arrays.stream(EnvironmentMetric.values()).map(spec -> metric(spec,
                observations.getOrDefault(spec.provider, new Observation(false, null, null, null)), now, marketKeyConfigured)).toList();
        List<Domain> domains = List.of("MACRO", "CRYPTO", "ONCHAIN").stream().map(id -> {
            List<Metric> part = metrics.stream().filter(m -> EnvironmentMetric.valueOf(m.id()).domain.equals(id)).toList();
            int ready = (int) part.stream().filter(m -> m.status().equals("READY")).count();
            String label = switch (id) { case "MACRO" -> "거시경제"; case "CRYPTO" -> "BTC·ETH 도미넌스"; default -> "온체인"; };
            String summary = ready == 0 ? "판단 보류" : ready < part.size() ? "부분 근거 · 상세 확인"
                    : switch (id) {
                        case "MACRO" -> part.get(0).interpretation() + " · " + part.get(1).interpretation();
                        case "CRYPTO" -> "BTC " + display(part.get(0).value()) + "% · ETH " + display(part.get(1).value()) + "%";
                        default -> part.get(0).interpretation();
                    };
            return new Domain(id, label, quality(ready, part.size()), ready * 100 / part.size(), summary, part);
        }).toList();
        int ready = (int) metrics.stream().filter(m -> m.status().equals("READY")).count();
        return new EnvironmentContext(now, "environment-v1.0", quality(ready, metrics.size()), ready * 100 / metrics.size(), domains,
                List.of("추세·파생환경과 독립적인 관측입니다. 종합 Regime에서 위험·구조·가치 구간으로 사용하며 방향 점수에 합산하지 않습니다. Signal은 아직 미구현입니다.",
                        "Coverage는 9개 관측 지표의 가용 비율이며 정확도·상승 확률이 아닙니다.",
                        "원천 공개시각과 수정 이력을 확보하지 못한 최신 자료입니다. 과거 시점에 알려져 있었다고 가정해 백테스트에 사용하지 않습니다.",
                        "환경·파생 관측 이력과 종합 Snapshot은 PostgreSQL에 보존합니다. 변화 설명은 별도 제공하며 기존 Regime 등급에는 아직 반영하지 않습니다. Google Trends·ETF 수급·청산은 후속 확장입니다."));
    }
    private Metric metric(EnvironmentMetric spec, Observation observation, Instant now, boolean marketKeyConfigured) {
        var snapshot = observation.snapshot();
        List<String> warnings = new ArrayList<>();
        if (snapshot != null && spec.provider.equals(snapshot.provider())) warnings.addAll(snapshot.warnings());
        List<Point> available = snapshot == null || !spec.provider.equals(snapshot.provider()) || snapshot.receivedAt().isAfter(now) ? List.of()
                : snapshot.series().getOrDefault(spec.name(), List.of()).stream().filter(p -> !p.end().isAfter(now) && !p.end().isAfter(snapshot.receivedAt()))
                    .sorted(java.util.Comparator.comparing(Point::end)).toList();
        Point last = available.isEmpty() ? null : available.getLast();
        String status = !observation.enabled() ? "DISABLED" : observation.error() != null ? "ERROR"
                : snapshot == null ? "WAITING" : last == null ? "INSUFFICIENT_DATA" : "READY";
        if (snapshot != null && !spec.provider.equals(snapshot.provider())) status = "ERROR";
        if (status.equals("READY") && (snapshot.receivedAt().plus(spec.provider.equals("COINGECKO") ? Duration.ofHours(1) : Duration.ofHours(18)).isBefore(now)
                || last.end().plus(spec.maxAge).isBefore(now))) status = "STALE";
        if (!status.equals("READY")) warnings.add("정상 근거가 아니므로 환경 판단에서 제외합니다. 값이 보이면 마지막 관측의 참고 값입니다.");
        if (observation.error() != null) warnings.add(observation.error());
        if (spec.domain.equals("MACRO")) warnings.add("일별 자료이며 주말·휴일·발표 지연이 있습니다. 7일 이내 관측만 사용하며 휴일의 값을 0으로 채우지 않습니다. UTC 기간 표기는 관측 날짜 경계이지 실제 공개시각이 아닙니다.");
        if (spec.domain.equals("ONCHAIN")) warnings.add("일별 자료의 관측 기간과 실제 수신시각은 다릅니다. 최근 72시간 이내 완료 구간만 사용하며 단기 진입 신호가 아닙니다.");
        if (spec.provider.equals("COINGECKO") && !marketKeyConfigured) warnings.add("무료 Demo 키 미설정: 시작 시 1회 조회만 하며 정기 수집하지 않습니다. 시장 수동 갱신은 15분에 1회 가능하고 1시간이 지나면 지연으로 표시합니다.");
        BigDecimal change = spec == EnvironmentMetric.ACTIVE_ADDRESSES || spec == EnvironmentMetric.TRANSACTIONS ? activityChange(available) : null;
        if ((spec == EnvironmentMetric.ACTIVE_ADDRESSES || spec == EnvironmentMetric.TRANSACTIONS) && change == null)
            warnings.add("연속 14일 또는 직전 7일의 양수 합계가 부족해 활동 변화율은 계산하지 않습니다.");
        String provider = snapshot == null ? switch (spec) {
            case VIX -> "CBOE"; case YIELD_10Y -> "US_TREASURY"; default -> spec.provider;
        } : snapshot.sourceProvider();
        String source = snapshot == null || snapshot.sourceUrl() == null ? spec.source : snapshot.sourceUrl();
        return new Metric(spec.name(), spec.label, provider, source, status,
                last == null ? null : last.value(), spec.unit, last == null ? null : last.start(), last == null ? null : last.end(),
                snapshot == null ? null : snapshot.receivedAt(), observation.attemptedAt(), change,
                status.equals("READY") ? interpretation(spec, last.value(), change) : "판단 보류", spec.formula, List.copyOf(warnings));
    }
    private String interpretation(EnvironmentMetric spec, BigDecimal value, BigDecimal change) {
        return switch (spec) {
            case VIX -> value.compareTo(BigDecimal.valueOf(30)) >= 0 ? "VIX 높은 변동성" : value.compareTo(BigDecimal.valueOf(20)) >= 0 ? "VIX 변동성 주의" : "VIX 20 미만";
            case YIELD_10Y -> value.compareTo(new BigDecimal("4.5")) >= 0 ? "높은 금리 수준" : "금리 4.5% 미만";
            case MVRV -> value.compareTo(BigDecimal.ONE) < 0 ? "MVRV 1 미만 · 실현가치 아래" : value.compareTo(BigDecimal.valueOf(3)) >= 0 ? "MVRV 3 이상 · 가치 괴리 확대" : "MVRV 1~3 구간";
            case ACTIVE_ADDRESSES, TRANSACTIONS -> change == null ? "일별 관측 · 변화 비교 부족"
                    : change.compareTo(BigDecimal.TEN) >= 0 ? "7일 평균 활동 증가" : change.compareTo(BigDecimal.TEN.negate()) <= 0 ? "7일 평균 활동 감소" : "7일 평균 변화 ±10% 이내";
            default -> "시장 구조 관측 · 증감 방향은 별도 이력 필요";
        };
    }
    static BigDecimal activityChange(List<Point> series) {
        if (series.size() < 14) return null;
        List<Point> points = series.subList(series.size() - 14, series.size());
        for (int i = 1; i < points.size(); i++) if (!points.get(i - 1).start().plusSeconds(86400).equals(points.get(i).start())) return null;
        BigDecimal older = BigDecimal.ZERO, recent = BigDecimal.ZERO;
        for (int i = 0; i < 14; i++) { if (i < 7) older = older.add(points.get(i).value()); else recent = recent.add(points.get(i).value()); }
        return older.signum() <= 0 ? null : recent.divide(older, MathContext.DECIMAL128).subtract(BigDecimal.ONE)
                .multiply(BigDecimal.valueOf(100)).setScale(4, RoundingMode.HALF_UP);
    }
    private String quality(int ready, int total) { return ready == 0 ? "INSUFFICIENT_DATA" : ready == total ? "READY" : "PARTIAL"; }
    private String display(BigDecimal value) { return value.setScale(2, RoundingMode.HALF_UP).toPlainString(); }
}
