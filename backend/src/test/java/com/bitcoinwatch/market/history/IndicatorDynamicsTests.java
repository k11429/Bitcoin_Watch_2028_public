package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Point;

class IndicatorDynamicsTests {
    private final IndicatorDynamicsEngine engine = new IndicatorDynamicsEngine();
    private final Instant start = Instant.parse("2026-08-01T00:00:00Z");
    private List<Point> daily(int days, String first, String last) {
        var points = new ArrayList<Point>();
        BigDecimal base = new BigDecimal(first), delta = new BigDecimal(last).subtract(base).divide(BigDecimal.valueOf(days), java.math.MathContext.DECIMAL128);
        for (int i = 0; i <= days; i++) points.add(new Point(start.plusSeconds(i*86400L), i == days ? new BigDecimal(last) : base.add(delta.multiply(BigDecimal.valueOf(i))), "id-"+i));
        return points;
    }
    private IndicatorDynamicsEngine.Change compare(String metric, List<Point> points) {
        return engine.compare(metric, metric, points, "7일", 0, Duration.ofDays(7), Duration.ZERO, Duration.ofDays(1), true, "READY");
    }
    @Test void sameCurrentValueCanHaveOppositeDirections() {
        var up = compare("MVRV", daily(7, "1.2", "2.0"));
        var down = compare("MVRV", daily(7, "2.8", "2.0"));
        assertThat(up.current()).isEqualByComparingTo(down.current());
        assertThat(up.direction()).isEqualTo("UP"); assertThat(down.direction()).isEqualTo("DOWN");
        assertThat(up.consecutiveChanges()).isEqualTo(7);
        assertThat(up.evidenceIds()).hasSize(8);
    }
    @Test void yieldUsesBasisPointsDominanceUsesPercentagePoints() {
        assertThat(compare("YIELD_10Y", daily(7,"4.2","4.5")).difference()).isEqualByComparingTo("30");
        assertThat(compare("YIELD_10Y", daily(7,"4.2","4.5")).changePercent()).isNull();
        assertThat(compare("BTC_DOMINANCE", daily(7,"58","59")).difference()).isEqualByComparingTo("1");
        assertThat(compare("BTC_DOMINANCE", daily(7,"58","59")).differenceUnit()).isEqualTo("%p");
    }
    @Test void insufficientAndGappedHistoryAreNotSideways() {
        var points = new ArrayList<>(daily(7,"1","2")); points.remove(3);
        assertThat(compare("MVRV", points).status()).isEqualTo("GAPPED_HISTORY");
        assertThat(compare("MVRV", List.of()).direction()).isEqualTo("UNKNOWN");
        assertThat(compare("MVRV", daily(6,"1","2")).status()).isEqualTo("INSUFFICIENT_HISTORY");
    }
    @Test void staleCurrentDataNeverReceivesChangeInterpretation() {
        var change = engine.compare("VIX", "VIX", daily(7,"10","20"), "5개 관측", 5, Duration.ZERO, Duration.ZERO, Duration.ofDays(4), true, "STALE");
        assertThat(change.status()).isEqualTo("CURRENT_UNAVAILABLE"); assertThat(change.current()).isNull();
    }
    @Test void fundingDistinguishesRelaxingNegativeBiasFromGrowingPositiveBias() {
        assertThat(IndicatorDynamicsEngine.funding(new BigDecimal("-0.03"), new BigDecimal("-0.01"))).contains("음수 편향 완화");
        assertThat(IndicatorDynamicsEngine.funding(new BigDecimal("0.01"), new BigDecimal("0.03"))).contains("양수 편향 확대");
        assertThat(IndicatorDynamicsEngine.funding(new BigDecimal("-0.01"), new BigDecimal("0.01"))).contains("부호 전환");
        assertThat(compare("FUNDING_RATE", daily(7,"-0.03","0.03")).changePercent()).isNull();
    }
    @Test void fundingNormalizesOnlyVerifiedSchedulesAndDropsInvalidGaps() {
        var raw = List.of(new Point(start, BigDecimal.ZERO,"a"), new Point(start.plusSeconds(4*3600),new BigDecimal("0.0001"),"b"),
                new Point(start.plusSeconds(12*3600),new BigDecimal("0.0001"),"c"));
        var end = start.plusSeconds(12*3600);
        var schedules = List.of(new com.bitcoinwatch.market.derivatives.FundingSchedule("BYBIT","BTCUSDT",240,"official",end,end,start,start.plusSeconds(4*3600)),
                new com.bitcoinwatch.market.derivatives.FundingSchedule("BYBIT","BTCUSDT",480,"official",end,end,start.plusSeconds(4*3600),end));
        var normalized = IndicatorDynamicsService.normalizedFunding(raw,schedules,"BYBIT",end).points();
        assertThat(normalized.getFirst().value()).isEqualByComparingTo("0.02");
        assertThat(normalized.getLast().value()).isEqualByComparingTo("0.01");
        assertThat(IndicatorDynamicsService.normalizedFunding(raw,List.of(),"BYBIT",end).points()).isEmpty();
        assertThat(IndicatorDynamicsService.normalizedFunding(List.of(raw.getFirst(),new Point(start.plusSeconds(30*3600), BigDecimal.ONE,"x")),schedules,"BYBIT",end.plusSeconds(30*3600)).points()).isEmpty();
    }
    @Test void fundingCurrentChangeAndPathShareTheSameMissingSettlementDecision() {
        var raw = new ArrayList<Point>();
        for (int i=0;i<25;i++) raw.add(new Point(start.plusSeconds(i*28800L),new BigDecimal("0.0004").add(new BigDecimal("0.00001").multiply(BigDecimal.valueOf(i))),"raw-"+i));
        var end = raw.getLast().at();
        var schedule = new com.bitcoinwatch.market.derivatives.FundingSchedule("BYBIT","BTCUSDT",480,"official",end,end,start,end);
        var valid = IndicatorDynamicsService.normalizedFunding(raw,List.of(schedule),"BYBIT",end);
        assertThat(new IndicatorPathEngine().analyze("FUNDING_RATE",valid.points(),"READY",true).status()).isEqualTo("READY");
        raw.remove(raw.size()-2);
        var gap = IndicatorDynamicsService.normalizedFunding(raw,List.of(schedule),"BYBIT",end);
        assertThat(gap.status()).isEqualTo("GAPPED_SETTLEMENTS"); assertThat(gap.points()).isEmpty();
        var snapshot = new com.bitcoinwatch.market.derivatives.DerivativesSnapshot("BYBIT",end,"test",raw.stream()
                .map(p -> new com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point(p.at(),p.value())).toList(),List.of(),List.of(),"BTC",List.of(schedule),"READY");
        assertThat(new com.bitcoinwatch.market.derivatives.FundingIntervalPolicy().evaluate(snapshot,end).status()).isEqualTo(gap.status());
        assertThat(new IndicatorPathEngine().analyze("FUNDING_RATE",raw,"READY",true).status()).isEqualTo("UNVERIFIED_INTERVAL");
    }
    @Test void macroObservationsAllowWeekendsButNotLongGaps() {
        var points = List.of(new Point(start, BigDecimal.TEN,"a"),new Point(start.plusSeconds(3*86400),BigDecimal.ONE,"b"));
        assertThat(engine.compare("VIX","VIX",points,"직전 관측",1,Duration.ZERO,Duration.ZERO,Duration.ofDays(4),true,"READY").status()).isEqualTo("READY");
    }
    @Test void sparseMarketEndpointsDoNotPretendToBeContinuousTrend() {
        var points=List.of(new Point(start,BigDecimal.TEN,"a"),new Point(start.plusSeconds(7*86400),BigDecimal.ONE,"b"));
        var change=engine.compare("MARKET_CAP","시총",points,"7일",0,Duration.ofDays(7),Duration.ofHours(1),Duration.ofDays(1),false,"READY");
        assertThat(change.status()).isEqualTo("READY"); assertThat(change.consecutiveChanges()).isZero();
    }
    @Test void zeroBaselineDoesNotGenerateInfinitePercentage() {
        assertThat(compare("ACTIVE_ADDRESSES", daily(7,"0","7")).changePercent()).isNull();
    }
}
