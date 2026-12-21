package com.bitcoinwatch.market.history;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.market.environment.EnvironmentService;
import com.bitcoinwatch.market.environment.EnvironmentContext;
import com.bitcoinwatch.market.derivatives.DerivativesService;
import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.market.derivatives.FundingSchedule;
import com.bitcoinwatch.market.derivatives.FundingIntervalPolicy;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.*;

@Service
public class IndicatorDynamicsService {
    public record HistoryAvailability(Instant from, Instant to, int loadedObservations, String note) { }
    public record MetricDynamics(String id, String area, String label, String provider, String currentQuality, List<Change> changes,
            IndicatorPathEngine.Path path, HistoryAvailability history) {
        public MetricDynamics(String id, String area, String label, String provider, String currentQuality, List<Change> changes, IndicatorPathEngine.Path path) {
            this(id, area, label, provider, currentQuality, changes, path, null);
        }
    }
    public record Report(Instant asOf, String ruleVersion, boolean appliedToRegime, List<MetricDynamics> metrics, String note) { }
    public record CapturedReport(Report report, List<String> observationIds) { }
    private final MarketHistoryStore store;
    private final EnvironmentService environment;
    private final DerivativesService derivatives;
    private final Clock clock;
    private final IndicatorDynamicsEngine engine = new IndicatorDynamicsEngine();
    private final IndicatorPathEngine paths = new IndicatorPathEngine();
    public IndicatorDynamicsService(MarketHistoryStore store, EnvironmentService environment, DerivativesService derivatives, Clock marketDataClock) {
        this.store = store; this.environment = environment; this.derivatives = derivatives; this.clock = marketDataClock;
    }
    public Report report() {
        Instant at = clock.instant();
        return calculate(at, environment.contextAt(at), derivatives.contextAt(at),
                provider -> derivatives.snapshotAt(provider.provider(), provider.receivedAt(), at).orElse(null)).report();
    }
    /** Uses the exact retained input of a publication; never calls the latest provider caches. */
    public CapturedReport reportAt(Instant at, EnvironmentContext environmentInput, DerivativesContext derivativesInput,
            Map<String, DerivativesSnapshot> retainedSnapshots) {
        if (!at.equals(environmentInput.asOf()) || !at.equals(derivativesInput.asOf()))
            throw new IllegalArgumentException("Publication inputs must share one evaluation time");
        return calculate(at, environmentInput, derivativesInput, provider -> {
            var retained = retainedSnapshots.get(provider.provider());
            return retained != null && retained.provider().equals(provider.provider())
                    && retained.source().equals(provider.source())
                    && retained.receivedAt().equals(provider.receivedAt()) && !retained.receivedAt().isAfter(at)
                    ? retained : null;
        });
    }
    private CapturedReport calculate(Instant at, EnvironmentContext environmentInput, DerivativesContext derivativesInput,
            Function<DerivativesContext.ProviderContext, DerivativesSnapshot> snapshotResolver) {
        Set<String> observations = new LinkedHashSet<>();
        List<MetricDynamics> results = new ArrayList<>();
        for (var domain : environmentInput.domains()) for (var metric : domain.metrics()) {
            boolean macro = domain.id().equals("MACRO"), market = domain.id().equals("CRYPTO");
            List<Change> changes = new ArrayList<>();
            HistoryAvailability availability = null;
            var path = IndicatorPathEngine.missing("STORAGE_ERROR", "이력 저장소 조회 실패 · 강도·지속성 해석 보류");
            try {
                var history = new ArrayList<>(store.observations(metric.id(), metric.provider(), macro ? "US_MACRO" : market ? "CRYPTO_GLOBAL" : "BTC",
                        at.minus(Duration.ofDays(45)), at, at, 500));
                // Fetch each hourly/path and long-window baseline directly; a latest-500 page is not a time range.
                if (market && metric.periodEnd() != null) for (int hours : MarketStructureHistory.QUERY_HOURS) {
                    Instant target = metric.periodEnd().minus(Duration.ofHours(hours));
                    for (var row : store.observations(metric.id(), metric.provider(), "CRYPTO_GLOBAL", target.minus(MarketStructureHistory.TOLERANCE),
                            target, at, 10)) if (history.stream().noneMatch(h -> h.id().equals(row.id()))) history.add(row);
                }
                history.forEach(row -> observations.add(row.id()));
                var points = sameSeries(history, metric.periodEnd(), metric.value());
                path = market ? paths.analyzeMarket(metric.id(), points, metric.status()) : paths.analyze(metric.id(), points, metric.status(), true);
                if (market) {
                    for (int i = 0; i < MarketStructureHistory.WINDOWS.size(); i++) changes.add(MarketStructureHistory.compare(engine,
                            metric.id(), metric.label(), points, MarketStructureHistory.WINDOWS.get(i), MarketStructureHistory.DURATIONS.get(i), metric.status()));
                    availability = new HistoryAvailability(points.isEmpty() ? null : points.getFirst().at(), points.isEmpty() ? null : points.getLast().at(), points.size(),
                            "같은 원천·집계 기준의 조회된 관측 범위예요. 이 범위 안의 모든 시간대가 채워졌다는 뜻은 아니에요. 현재 CoinGecko 수집 경로는 과거 도미넌스를 소급 조회하지 않아요.");
                } else for (int period : macro ? new int[]{5,20} : new int[]{7,30}) {
                    String window = macro ? period + "개 일별 관측 전 대비" : period + "일 전 대비";
                    changes.add(engine.compare(metric.id(), metric.label(), points, window, macro ? period : 0,
                            Duration.ofDays(period), market ? Duration.ofHours(1) : Duration.ZERO,
                            Duration.ofDays(macro ? 4 : 1), !market, metric.status()));
                }
            } catch (org.springframework.dao.DataAccessException failure) { changes.add(IndicatorDynamicsEngine.missing("이력 비교", "STORAGE_ERROR", "이력 저장소 조회 실패 · 변화 해석 보류")); }
            results.add(new MetricDynamics(metric.id(), domain.id(), metric.label(), metric.provider(), metric.status(), List.copyOf(changes), path, availability));
        }
        for (var provider : derivativesInput.providers()) for (String metric : List.of("FUNDING_RATE", "OPEN_INTEREST_BTC")) {
            List<Change> changes = new ArrayList<>();
            boolean funding = metric.equals("FUNDING_RATE");
            String quality = funding ? provider.fundingQuality() : provider.priceOiQuality();
            var path = IndicatorPathEngine.missing("STORAGE_ERROR", "이력 저장소 조회 실패 · 강도·지속성 해석 보류");
            try {
                Instant expectedAt = provider.metrics() == null ? null : funding ? provider.metrics().fundingAt() : provider.metrics().windowEnd();
                BigDecimal expected = provider.metrics() == null ? null : funding ? null : provider.metrics().openInterestBtc();
                var source = funding ? snapshotResolver.apply(provider) : null;
                Instant knownAt = funding && source != null ? source.receivedAt() : at;
                var history = store.observations(metric, provider.provider(), "BTCUSDT", knownAt.minus(Duration.ofDays(8)), knownAt, knownAt, 500);
                history.forEach(row -> observations.add(row.id()));
                if (funding && source != null && expectedAt != null) expected = source.funding().stream()
                        .filter(p -> p.at().equals(expectedAt) && !p.at().isAfter(knownAt)).map(DerivativesSnapshot.Point::value).findFirst().orElse(null);
                // Funding is anchored to the exact raw value and receipt used by the current warning, not a later recovery correction.
                var raw = funding && (source == null || expected == null) ? List.<Point>of() : sameSeries(history, expectedAt, expected);
                var normalized = funding ? normalizedFunding(raw, source == null ? List.of() : source.fundingSchedules(), provider.provider(), knownAt) : null;
                var points = funding ? normalized.points() : raw;
                path = funding && "READY".equals(quality) && !"READY".equals(normalized.status())
                        ? IndicatorPathEngine.missing(normalized.status(), normalized.reason()) : paths.analyze(metric, points, quality, true);
                if (funding) changes.add("READY".equals(quality) && !"READY".equals(normalized.status())
                        ? IndicatorDynamicsEngine.missing("직전 확정 정산 대비", normalized.status(), normalized.reason())
                        : engine.compare(metric, "Funding", points, "직전 확정 정산 대비", 1, Duration.ZERO, Duration.ZERO, Duration.ofHours(24).plusSeconds(1), true, quality));
                else for (int hours : new int[]{4,24}) changes.add(engine.compare(metric, "미결제약정", points, hours + "시간 전 대비", 0,
                        Duration.ofHours(hours), Duration.ZERO, Duration.ofMinutes(5), true, quality));
            } catch (org.springframework.dao.DataAccessException failure) { changes.add(IndicatorDynamicsEngine.missing("이력 비교", "STORAGE_ERROR", "이력 저장소 조회 실패 · 변화 해석 보류")); }
            results.add(new MetricDynamics(metric, "DERIVATIVES", funding ? "Funding" : "미결제약정", provider.provider(), quality, List.copyOf(changes), path));
        }
        return new CapturedReport(new Report(at, "indicator-dynamics-v1.3", false, List.copyOf(results),
                "변화 설명 전용 · 기존 Regime 등급/점수는 변경하지 않아요. 현재값 확보율과 이력 확보는 별개이며, 증감은 검증된 추세·매매 신호가 아니에요."),
                List.copyOf(observations));
    }
    private List<Point> sameSeries(List<MarketHistoryStore.ObservationVersion> rows, Instant expectedAt, BigDecimal expectedValue) {
        if (rows.isEmpty() || expectedAt == null) return List.of();
        var last = rows.stream().filter(r -> r.end().equals(expectedAt.truncatedTo(java.time.temporal.ChronoUnit.MICROS)))
                .filter(r -> expectedValue == null || r.value().compareTo(expectedValue) == 0).findFirst();
        if (last.isEmpty()) return List.of();
        var anchor = last.get();
        return rows.stream().filter(r -> !r.end().isAfter(anchor.end()) && r.unit().equals(anchor.unit()) && r.basis().equals(anchor.basis())
                && r.definitionVersion().equals(anchor.definitionVersion()) && r.source().equals(anchor.source()))
                .map(r -> new Point(r.end(), r.value(), r.id())).sorted(Comparator.comparing(Point::at)).toList();
    }
    record FundingSeries(String status, String reason, List<Point> points) { }
    static FundingSeries normalizedFunding(List<Point> input, List<FundingSchedule> schedules, String provider, Instant asOf) {
        var unique = new java.util.TreeMap<Instant, Point>();
        for (var point : input) if (!point.at().isAfter(asOf)) {
            var old = unique.putIfAbsent(point.at(), point);
            if (old != null && old.value().compareTo(point.value()) != 0)
                return new FundingSeries("INVALID_HISTORY", "동일 시각의 Funding 원값이 충돌해요.", List.of());
        }
        var points = List.copyOf(unique.values());
        List<Point> result = new ArrayList<>();
        var policy = new FundingIntervalPolicy();
        var quality = FundingIntervalPolicy.missing("INSUFFICIENT_HISTORY", "검증된 Funding 정산 비교 이력이 부족해요.", null);
        for (int i = 1; i < points.size(); i++) {
            var previous = points.get(i - 1); var current = points.get(i);
            quality = policy.evaluatePair(provider, new DerivativesSnapshot.Point(previous.at(), previous.value()),
                    new DerivativesSnapshot.Point(current.at(), current.value()), schedules, asOf);
            if (!quality.ready()) { result.clear(); continue; }
            result.add(new Point(current.at(), quality.normalized8hPercent(), current.evidenceId(),
                    List.of(previous.evidenceId(), current.evidenceId()), quality.intervalHours()));
        }
        return new FundingSeries(quality.status(), quality.reason(), List.copyOf(result));
    }
}
