package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Point;

class IndicatorPathTests {
    private final IndicatorPathEngine engine = new IndicatorPathEngine();
    private final Instant start = Instant.parse("2026-08-01T00:00:00Z");
    private List<Point> points(String initial, List<String> deltas, int seconds) {
        var result = new ArrayList<Point>();
        BigDecimal value = new BigDecimal(initial);
        result.add(new Point(start, value, "0"));
        for (String delta : deltas) { value = value.add(new BigDecimal(delta)); result.add(new Point(start.plusSeconds((long)result.size()*seconds), value, ""+result.size())); }
        return result;
    }
    private List<Point> daily(String last) { var steps = new ArrayList<>(Collections.nCopies(20, "1")); steps.add(last); return points("10", steps, 86400); }
    private IndicatorPathEngine.Path path(String metric, List<Point> points) { return engine.analyze(metric, points, "READY", true); }
    @Test void latestShockDoesNotInflateItsOwnReference() {
        var result = path("VIX", daily("10"));
        assertThat(result.typicalStep()).isEqualByComparingTo("1");
        assertThat(result.magnitudeRatio()).isEqualByComparingTo("10");
        assertThat(result.baselineSamples()).isEqualTo(20);
        assertThat(result.baselineTo()).isEqualTo(result.from());
        assertThat(result.evidenceIds()).hasSize(22);
    }
    @Test void reversalNeedsPreviousThreeAndNewThreeUniqueChanges() {
        for (int count : new int[]{1,2,3}) {
            var steps = new ArrayList<>(Collections.nCopies(21-count, "-1")); steps.addAll(Collections.nCopies(count, "1"));
            var result = path("VIX", points("100", steps, 86400));
            assertThat(result.consecutiveSteps()).isEqualTo(count);
            assertThat(result.transition()).isEqualTo(count < 3 ? "REVERSAL_CANDIDATE" : "REVERSAL_RULE_MET");
        }
    }
    @Test void deadBandIncludesExactBoundaryAndBreaksRuns() {
        assertThat(path("VIX", daily("0.25")).direction()).isEqualTo("WITHIN_BAND");
        assertThat(path("VIX", daily("-0.25")).consecutiveSteps()).isZero();
        assertThat(path("VIX", daily("0.250001")).direction()).isEqualTo("UP");
        var steps = new ArrayList<>(Collections.nCopies(17, "-1")); steps.addAll(List.of("0.01", "1", "1", "1"));
        assertThat(path("VIX", points("100", steps,86400)).transition()).isEqualTo("NO_CONFIRMED_REVERSAL");
    }
    @Test void flatReferenceNeverProducesInfinityOrFalseSideways() {
        var steps = new ArrayList<>(Collections.nCopies(20, "0")); steps.add("1");
        var result = path("MVRV", points("1", steps,86400));
        assertThat(result.status()).isEqualTo("FLAT_BASELINE");
        assertThat(result.magnitudeRatio()).isNull(); assertThat(result.direction()).isEqualTo("UNKNOWN");
    }
    @Test void sameEndpointOppositePathsRemainDistinct() {
        var up = path("VIX", daily("1"));
        var down = path("VIX", points("52",Collections.nCopies(21,"-1"),86400));
        assertThat(up.direction()).isEqualTo("UP"); assertThat(down.direction()).isEqualTo("DOWN");
    }
    @Test void unitsAreMetricSpecificAndFundingNeverUsesRelativeRate() {
        var yield = path("YIELD_10Y", points("4.0",Collections.nCopies(21,"0.01"),86400));
        assertThat(yield.latestStep()).isEqualByComparingTo("1"); assertThat(yield.stepUnit()).isEqualTo("bp");
        var funding = path("FUNDING_RATE", points("-0.01",Collections.nCopies(21,"0.001"),28800).stream()
                .map(p -> new Point(p.at(),p.value(),p.evidenceId(),p.dependencies(),BigDecimal.valueOf(8))).toList());
        assertThat(funding.latestStep()).isEqualByComparingTo("0.001"); assertThat(funding.stepUnit()).isEqualTo("%p");
        assertThat(path("MVRV", daily("1")).stepUnit()).isEqualTo("배");
    }
    @Test void oiUsesTwentyOneHourlyChangesButValidatesEveryFiveMinutePoint() {
        var input = points("100",Collections.nCopies(252,"1"),300);
        var result = path("OPEN_INTEREST_BTC", input);
        assertThat(result.status()).isEqualTo("READY"); assertThat(result.interval()).isEqualTo("1시간");
        assertThat(result.evidenceIds()).hasSize(253);
        assertThat(Duration.between(result.from(),result.to())).isEqualTo(Duration.ofHours(1));
        var gap = new ArrayList<>(input); gap.addFirst(new Point(start.minusSeconds(300),new BigDecimal("99"),"older")); gap.remove(20);
        assertThat(path("OPEN_INTEREST_BTC", gap).status()).isEqualTo("GAPPED_HISTORY");
    }
    @Test void relativeMetricsRejectZeroDenominatorAndDoNotConfuseCountsWithPrices() {
        assertThat(path("ACTIVE_ADDRESSES", points("0",Collections.nCopies(21,"1"),86400)).status()).isEqualTo("INVALID_BASELINE");
        assertThat(path("TRANSACTIONS", daily("1")).stepUnit()).isEqualTo("%");
    }
    @Test void currentQualityAndIrregularHistoryAreSeparateFromReadyEndpoints() {
        assertThat(engine.analyze("VIX",daily("1"),"STALE",true).status()).isEqualTo("CURRENT_UNAVAILABLE");
        assertThat(engine.analyze("MARKET_CAP",daily("1"),"READY",false).status()).isEqualTo("IRREGULAR_HISTORY");
        assertThat(path("VIX", daily("1").subList(1,22)).status()).isEqualTo("INSUFFICIENT_HISTORY");
    }
    @Test void repeatedEvaluationAndInputOrderDoNotIncreasePersistence() {
        var input = daily("1"); var first = path("VIX", input);
        var reversed = new ArrayList<>(input); Collections.reverse(reversed);
        assertThat(path("VIX", reversed)).isEqualTo(first);
        assertThat(path("VIX", input)).isEqualTo(first);
        assertThat(first.consecutiveSteps()).isEqualTo(10);
    }
    @Test void holidaysAreAllowedButDuplicatesAndLongGapsAreNot() {
        var input = daily("1"); var duplicate = new ArrayList<>(input); duplicate.set(10, input.get(9));
        assertThat(path("VIX",duplicate).status()).isEqualTo("GAPPED_HISTORY");
        var weekend = new ArrayList<Point>();
        for (int i=0;i<input.size();i++) { var p=input.get(i); weekend.add(new Point(p.at().plusSeconds(i>=10 ? 2*86400 : 0),p.value(),p.evidenceId())); }
        assertThat(path("VIX",weekend).status()).isEqualTo("READY");
        assertThat(path("MVRV",weekend).status()).isEqualTo("GAPPED_HISTORY");
    }
}
