package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.derivatives.DerivativesService;
import com.bitcoinwatch.market.environment.EnvironmentContext;
import com.bitcoinwatch.market.environment.EnvironmentService;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Point;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class MarketStructureHistoryTests {
    static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");
    final IndicatorDynamicsEngine changes = new IndicatorDynamicsEngine();
    final IndicatorPathEngine paths = new IndicatorPathEngine();
    static Point point(Instant at, String value) { return new Point(at, new BigDecimal(value), at.toString()); }
    List<Point> hourly() {
        return java.util.stream.IntStream.rangeClosed(0, 21).mapToObj(i -> point(NOW.minusSeconds((21L-i)*3600), "" + (50+i))).toList();
    }
    IndicatorDynamicsEngine.Change compare(List<Point> points, int hours) {
        return MarketStructureHistory.compare(changes, "BTC_DOMINANCE", "BTC 도미넌스", points, hours + "시간 전 대비", Duration.ofHours(hours), "READY");
    }
    @Test void oneAndFourHourChangesWorkBeforeSevenDaysHaveAccumulated() {
        var one = compare(hourly(), 1); var four = compare(hourly(), 4); var week = compare(hourly(), 168);
        assertThat(one.status()).isEqualTo("READY"); assertThat(one.difference()).isEqualByComparingTo("1");
        assertThat(one.differenceUnit()).isEqualTo("%p"); assertThat(one.changePercent()).isNull();
        assertThat(four.difference()).isEqualByComparingTo("4");
        assertThat(week.status()).isEqualTo("WINDOW_NOT_COVERED"); assertThat(week.difference()).isNull();
        assertThat(week.interpretation()).contains("필요한 기준", "KST", "수집 전/중단 중");
        assertThat(one.samples()).isEqualTo(2); assertThat(one.consecutiveChanges()).isZero();
    }
    @Test void choosesOnlyPriorObservationAndExposesActualTime() {
        var target = NOW.minusSeconds(3600);
        var input = List.of(point(target.minusSeconds(300), "57"), point(target.plusSeconds(1), "59"), point(NOW, "58"));
        assertThat(compare(input, 1).previous()).isEqualByComparingTo("57");
        assertThat(compare(input, 1).from()).isEqualTo(target.minusSeconds(300));
    }
    @Test void toleranceBoundaryIsInclusiveButDoesNotCarryOlderValuesForward() {
        var target = NOW.minusSeconds(3600);
        assertThat(compare(List.of(point(target.minusSeconds(2700), "57"), point(NOW,"58")), 1).status()).isEqualTo("READY");
        var missing = compare(List.of(point(target.minusSeconds(2701), "57"), point(NOW,"58")), 1);
        assertThat(missing.status()).isEqualTo("BASELINE_NOT_OBSERVED"); assertThat(missing.current()).isNull();
    }
    @Test void duplicateOrAbsentAnchorIsNotReportedAsHistoryAccumulating() {
        assertThat(compare(List.of(), 1).status()).isEqualTo("ANCHOR_UNAVAILABLE");
        assertThat(compare(List.of(point(NOW,"58"),point(NOW,"59")), 1).status()).isEqualTo("DUPLICATE_HISTORY");
        assertThat(paths.analyzeMarket("BTC_DOMINANCE", List.of(point(NOW,"58"),point(NOW,"59")), "READY").status()).isEqualTo("DUPLICATE_HISTORY");
    }
    @Test void marketPathUsesTwentyTwoHourlySamplesAndCorrectPercentagePointUnits() {
        for (String metric : List.of("BTC_DOMINANCE","ETH_DOMINANCE")) {
            var path = paths.analyzeMarket(metric,hourly(),"READY");
            assertThat(path.status()).isEqualTo("READY"); assertThat(path.policyVersion()).isEqualTo(IndicatorPathEngine.MARKET_VERSION);
            assertThat(path.stepUnit()).isEqualTo("%p"); assertThat(path.latestStep()).isEqualByComparingTo("1");
            assertThat(path.typicalStep()).isEqualByComparingTo("1"); assertThat(path.baselineSamples()).isEqualTo(20);
            assertThat(path.interval()).isEqualTo("1시간별 대표 관측"); assertThat(path.evidenceIds()).hasSize(22);
        }
        assertThat(paths.analyzeMarket("MARKET_CAP",hourly(),"READY").stepUnit()).isEqualTo("%");
        assertThat(paths.analyzeMarket("VOLUME_24H",hourly(),"READY").stepUnit()).isEqualTo("%");
    }
    @Test void manyIrregularSamplesDoNotReplaceMissingHourlySlots() {
        var repeated = java.util.stream.IntStream.range(0, 100).mapToObj(i -> point(NOW.minusSeconds(i*10L), "58")).toList();
        var path = paths.analyzeMarket("BTC_DOMINANCE", repeated, "READY");
        assertThat(path.status()).isEqualTo("HOURLY_HISTORY_INCOMPLETE"); assertThat(path.explanation()).contains("22개 중 1개");
        var missing = new ArrayList<>(hourly()); missing.remove(10);
        assertThat(paths.analyzeMarket("BTC_DOMINANCE",missing,"READY").explanation()).contains("22개 중 21개");
    }
    @Test void pathDoesNotUseLongWindowPointsAsSubstitutesAndKeepsActualReceiptTimes() {
        var points = new ArrayList<>(hourly());
        points.add(point(NOW.minusSeconds(30L*86400), "20"));
        var shifted = points.stream().map(p -> p.at().equals(NOW) ? p : point(p.at().minusSeconds(600), p.value().toString())).toList();
        var path = paths.analyzeMarket("BTC_DOMINANCE",shifted,"READY");
        assertThat(path.status()).isEqualTo("READY"); assertThat(path.from()).isEqualTo(NOW.minusSeconds(4200));
        assertThat(path.evidenceIds()).hasSize(22); assertThat(path.baselineFrom()).isEqualTo(NOW.minusSeconds(21*3600+600));
    }
    @Test void zeroBaselineCurrentFailureAndFlatPricesAreNotPositiveSignals() {
        var flat = hourly().stream().map(p -> point(p.at(), "58")).toList();
        assertThat(paths.analyzeMarket("BTC_DOMINANCE", flat,"READY").status()).isEqualTo("FLAT_BASELINE");
        assertThat(paths.analyzeMarket("BTC_DOMINANCE", hourly(),"STALE").status()).isEqualTo("CURRENT_UNAVAILABLE");
        var zeros = hourly().stream().map(p -> point(p.at(), "0")).toList();
        assertThat(paths.analyzeMarket("MARKET_CAP", zeros,"READY").policyVersion()).isEqualTo(IndicatorPathEngine.MARKET_VERSION);
        assertThat(paths.analyzeMarket("MARKET_CAP", zeros,"READY").status()).isEqualTo("INVALID_BASELINE");
    }
    @Test void serviceQueriesThirtyDayBaselineOutsideLatestPageAndKeepsOldPublicationsSeparate() {
        var store = mock(MarketHistoryStore.class); var environment = mock(EnvironmentService.class); var derivatives = mock(DerivativesService.class);
        var current = new EnvironmentContext.Metric("BTC_DOMINANCE","BTC 도미넌스","COINGECKO","source","READY",new BigDecimal("58"),"%",
                NOW,NOW,NOW,NOW,null,"","",List.of());
        var env = new EnvironmentContext(NOW,"environment-v1", "READY",100,List.of(new EnvironmentContext.Domain("CRYPTO","시장","READY",100,"",List.of(current))),List.of());
        var derivative = new DerivativesContext(NOW,"derivatives-v1.1","WAITING","WAITING",0,"",List.of());
        when(environment.contextAt(NOW)).thenReturn(env); when(derivatives.contextAt(NOW)).thenReturn(derivative);
        var latest = java.util.stream.IntStream.range(0,500).mapToObj(i -> row(NOW.minusSeconds(i*60L), "58", "snapshot")).toList();
        when(store.observations("BTC_DOMINANCE","COINGECKO","CRYPTO_GLOBAL",NOW.minus(Duration.ofDays(45)),NOW,NOW,500)).thenReturn(latest);
        var target = NOW.minus(Duration.ofDays(30));
        when(store.observations("BTC_DOMINANCE","COINGECKO","CRYPTO_GLOBAL",target.minus(MarketStructureHistory.TOLERANCE),target,NOW,10))
                .thenReturn(List.of(row(target,"57","snapshot")));
        var service = new IndicatorDynamicsService(store,environment,derivatives,Clock.fixed(NOW,ZoneOffset.UTC));
        var report = service.report(); var metric = report.metrics().getFirst();
        assertThat(metric.changes()).hasSize(5); assertThat(metric.changes().getLast().status()).isEqualTo("READY");
        assertThat(metric.changes().getLast().difference()).isEqualByComparingTo("1");
        assertThat(metric.history().loadedObservations()).isEqualTo(501);
        assertThat(report.appliedToRegime()).isFalse(); assertThat(report.ruleVersion()).isEqualTo("indicator-dynamics-v1.3");
        var captured = service.reportAt(NOW, env, derivative, Map.of());
        assertThat(captured.observationIds()).contains(target.toString());
        when(store.observations("BTC_DOMINANCE","COINGECKO","CRYPTO_GLOBAL",target.minus(MarketStructureHistory.TOLERANCE),target,NOW,10))
                .thenReturn(List.of(row(target,"57","different-denominator")));
        assertThat(service.report().metrics().getFirst().changes().getLast().difference()).isNull();
    }
    static MarketHistoryStore.ObservationVersion row(Instant at, String value, String basis) {
        return new MarketHistoryStore.ObservationVersion(at.toString(),1,"COINGECKO","BTC_DOMINANCE","CRYPTO_GLOBAL","%","environment-observation-v1",
                basis,"https://api.coingecko.com/api/v3/global",at,at,new BigDecimal(value),NOW,null);
    }
}
