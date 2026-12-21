package com.bitcoinwatch.analysis.regime;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.Inputs;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.derivatives.DerivativesEngine;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;
import com.bitcoinwatch.market.derivatives.FundingSchedule;
import com.bitcoinwatch.market.environment.EnvironmentContext;
import com.bitcoinwatch.market.environment.EnvironmentContext.Metric;

class CompositeRegimeEngineTests {
    private static final Instant NOW = Instant.parse("2026-09-08T13:00:00Z");
    private final CompositeRegimeEngine engine = new CompositeRegimeEngine();
    private static BigDecimal n(String value) { return new BigDecimal(value); }
    private TrendStateResult trend(String state, Integer score) {
        return new TrendStateResult(NOW, "trend-v2.0", "CLOSED_ONLY", state, score, score == null ? "INSUFFICIENT_DATA" : "READY", score == null ? 0 : 100, "trend",
                List.of("4h", "1d", "1w").stream().map(tf -> new TrendStateResult.TimeframeEvidence(tf, Map.of("4h",25,"1d",45,"1w",30).get(tf),
                        NOW.minusSeconds(3600), NOW, n("100"), 250, 1, score == null ? "INSUFFICIENT_DATA" : "READY", state, score,
                        score == null ? 0 : 100, List.of(), List.of())).toList());
    }
    private DerivativesContext derivatives(String first, String second) {
        return new DerivativesEngine().analyze(Map.of("BINANCE_FUTURES", derivativeObservation("BINANCE_FUTURES", first),
                "BYBIT", derivativeObservation("BYBIT", second)), NOW, java.time.Duration.ofMinutes(3));
    }
    private DerivativesEngine.Observation derivativeObservation(String id, String state) {
        String price = switch (state) { case "BUILDUP_DOWN", "SHORT_CROWDING" -> "99";
            case "BUILDUP_UP", "LONG_CROWDING", "DELEVERAGING" -> "101"; default -> "100"; };
        String oi = switch (state) { case "BUILDUP_UP", "BUILDUP_DOWN", "LONG_CROWDING", "SHORT_CROWDING" -> "1020";
            case "DELEVERAGING" -> "980"; default -> "1000"; };
        String rate = switch (state) { case "LONG_CROWDING", "POSITIVE_FUNDING_EXTREME" -> "0.0004";
            case "SHORT_CROWDING", "NEGATIVE_FUNDING_EXTREME" -> "-0.0004"; default -> "0.0001"; };
        return new DerivativesEngine.Observation(true, snapshot(id, price, oi, rate), NOW, state.equals("ERROR") ? "Fixture provider failure" : null);
    }
    private DerivativesSnapshot snapshot(String id, String price, String oi, String rate) {
        return new DerivativesSnapshot(id, NOW, "https://example.test", List.of(new Point(NOW.minusSeconds(9*3600), n(rate)),
                new Point(NOW.minusSeconds(3600), n(rate))),
                List.of(new Point(NOW.minusSeconds(3900), n("1000")), new Point(NOW.minusSeconds(300), n(oi))),
                List.of(new Point(NOW.minusSeconds(3900), n("100")), new Point(NOW.minusSeconds(300), n(price))), "SINGLE_SIDE",
                List.of(new FundingSchedule(id, "BTCUSDT", 480, "https://example.test/explicit-fixture", NOW, NOW, NOW.minusSeconds(20*3600), NOW)), "READY");
    }
    private Metric metric(String id, String provider, String value) {
        boolean crypto = provider.equals("COINGECKO");
        return new Metric(id,id,provider,"https://example.test","READY",n(value),id.equals("YIELD_10Y") ? "%" : "지수",
                NOW.minusSeconds(crypto ? 600 : 86400 + 600),NOW.minusSeconds(600),NOW,NOW,null,"observation","formula",List.of());
    }
    private EnvironmentContext environment(String vix, String yield, String mvrv) {
        return new EnvironmentContext(NOW,"environment-v1.0","READY",100,List.of(
                new EnvironmentContext.Domain("MACRO","macro","READY",100,"macro",List.of(metric("VIX","CBOE",vix),metric("YIELD_10Y","US_TREASURY",yield))),
                new EnvironmentContext.Domain("CRYPTO","crypto","READY",100,"crypto",List.of(metric("BTC_DOMINANCE","COINGECKO","60"),metric("ETH_DOMINANCE","COINGECKO","12"),metric("MARKET_CAP","COINGECKO","1000000"),metric("VOLUME_24H","COINGECKO","100000"))),
                new EnvironmentContext.Domain("ONCHAIN","onchain","READY",100,"onchain",List.of(metric("MVRV","COINMETRICS",mvrv),metric("ACTIVE_ADDRESSES","COINMETRICS","123"),metric("TRANSACTIONS","COINMETRICS","456")))),List.of());
    }
    private Inputs input(String vix, String yield, String mvrv, String derivative) {
        return new Inputs(NOW,"BINANCE_SPOT:BTCUSDT",trend("UPTREND",65),derivatives(derivative,derivative),environment(vix,yield,mvrv),false);
    }
    private Inputs changeMetric(Inputs input, String id, UnaryOperator<Metric> change) {
        var old = input.environment();
        var domains = old.domains().stream().map(d -> new EnvironmentContext.Domain(d.id(),d.label(),d.quality(),d.coveragePercent(),d.summary(),d.metrics().stream()
                .map(m -> m.id().equals(id) ? change.apply(m) : m).toList())).toList();
        return new Inputs(NOW,input.market(),input.trend(),input.derivatives(),new EnvironmentContext(NOW,old.ruleVersion(),old.quality(),old.coveragePercent(),domains,old.limitations()),false);
    }
    private Metric changed(Metric m, String status, Instant end, Instant received) {
        return new Metric(m.id(),m.label(),m.provider(),m.source(),status,m.value(),m.unit(),end.minusSeconds(86400),end,received,m.lastAttemptAt(),m.changePercent(),m.interpretation(),m.formula(),m.warnings());
    }
    @ParameterizedTest @CsvSource({"19.99,4.49,NO_ELEVATED_FLAG", "20,4.49,CAUTION", "29.99,4.49,CAUTION", "30,4.49,HIGH", "10,4.5,CAUTION"})
    void macroRiskBoundariesDoNotReverseDirection(String vix, String yield, String risk) {
        var result = engine.analyze(input(vix,yield,"2","NO_STRONG_PATTERN"));
        assertThat(result.direction()).isEqualTo("UPTREND"); assertThat(result.risk()).isEqualTo(risk);
        assertThat(result.coveragePercent()).isEqualTo(100); assertThat(result.quality()).isEqualTo("READY");
        if (!risk.equals("NO_ELEVATED_FLAG")) assertThat(result.conflicts()).anyMatch(c -> c.contains("상승 조건 우세와 위험"));
    }
    @ParameterizedTest @CsvSource({"LONG_CROWDING,HIGH", "SHORT_CROWDING,HIGH", "DELEVERAGING,HIGH", "POSITIVE_FUNDING_EXTREME,CAUTION", "NEGATIVE_FUNDING_EXTREME,CAUTION", "BUILDUP_DOWN,NO_ELEVATED_FLAG"})
    void derivativeRiskDoesNotDoubleCountPrice(String state, String expected) {
        var result = engine.analyze(input("10","4","2",state));
        assertThat(result.risk()).isEqualTo(expected); assertThat(result.direction()).isEqualTo("UPTREND");
        assertThat(result.areas().get(1).role()).isEqualTo("RISK");
    }
    @ParameterizedTest @CsvSource({"0.99,BELOW_REALIZED_VALUE", "1,MVRV_1_TO_3", "2.99,MVRV_1_TO_3", "3,VALUATION_GAP_HIGH"})
    void cycleBoundariesRemainSeparate(String mvrv, String cycle) {
        var result = engine.analyze(input("10","4",mvrv,"NO_STRONG_PATTERN"));
        assertThat(result.cycle()).isEqualTo(cycle); assertThat(result.direction()).isEqualTo("UPTREND");
        assertThat(result.risk()).isEqualTo("NO_ELEVATED_FLAG");
    }
    @Test void missingRequiredTrendHoldsCompositeEvenWithOtherHealthyAreas() {
        var in = input("30","5","2","LONG_CROWDING");
        var result = engine.analyze(new Inputs(NOW,in.market(),trend("INSUFFICIENT_DATA",null),in.derivatives(),in.environment(),false));
        assertThat(result.quality()).isEqualTo("INSUFFICIENT_DATA"); assertThat(result.direction()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(result.risk()).isEqualTo("HIGH"); assertThat(result.coveragePercent()).isEqualTo(80);
        assertThat(result.confidence()).isEqualTo("INSUFFICIENT_EVIDENCE");
    }
    @Test void partialMacroExcludesErrorEvenWhenCachedValueIsHigh() {
        var in = changeMetric(input("50","4","2","NO_STRONG_PATTERN"),"VIX",m -> changed(m,"ERROR",m.periodEnd(),m.receivedAt()));
        var result = engine.analyze(in);
        assertThat(result.risk()).isEqualTo("PARTIAL_UNKNOWN"); assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.coveragePercent()).isEqualTo(90); assertThat(result.areas().get(2).reasons()).hasSize(1);
    }
    @Test void staleAndFutureMetricTimestampsAreRejectedDespiteReadyLabel() {
        for (var times : List.of(List.of(NOW.minusSeconds(9*86400),NOW),List.of(NOW.plusSeconds(1),NOW),List.of(NOW,NOW.plusSeconds(1)),List.of(NOW.minusSeconds(86400),NOW.minusSeconds(19*3600)))) {
            var result = engine.analyze(changeMetric(input("50","4","2","NO_STRONG_PATTERN"),"VIX",m -> changed(m,"READY",times.get(0),times.get(1))));
            assertThat(result.quality()).isEqualTo("PARTIAL"); assertThat(result.risk()).isEqualTo("PARTIAL_UNKNOWN");
        }
    }
    @Test void noRiskSourcesMeansUnknownNotSafe() {
        var in = input("10","4","2","ERROR");
        in = changeMetric(in,"VIX",m -> changed(m,"ERROR",m.periodEnd(),m.receivedAt()));
        in = changeMetric(in,"YIELD_10Y",m -> changed(m,"DISABLED",m.periodEnd(),m.receivedAt()));
        assertThat(engine.analyze(in).risk()).isEqualTo("UNKNOWN");
    }
    @Test void opposingDerivativeProvidersPreserveMaximumRiskAndConflict() {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),derivatives("LONG_CROWDING","BUILDUP_DOWN"),in.environment(),false));
        assertThat(result.risk()).isEqualTo("HIGH"); assertThat(result.conflicts()).anyMatch(c -> c.contains("거래소별"));
    }
    @Test void identicalSnapshotIsDeterministicAndContainsProvenance() {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        assertThat(engine.analyze(in)).isEqualTo(engine.analyze(in));
        assertThat(engine.analyze(in).inputs()).isSameAs(in);
        assertThat(engine.analyze(in).inputs().historicalReplayEligible()).isFalse();
        assertThat(engine.analyze(in).areas().stream().flatMap(a -> a.reasons().stream()).map(CompositeRegimeContext.Reason::id).toList()).doesNotHaveDuplicates();
    }
    @Test void historicalOrMismatchedEvaluationIsNotAccepted() {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        assertThatThrownBy(() -> engine.analyze(new Inputs(NOW,in.market(),in.trend(),in.derivatives(),in.environment(),true))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> engine.analyze(new Inputs(NOW.minusSeconds(1),in.market(),in.trend(),in.derivatives(),in.environment(),false))).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void staleOrMissingHorizonCannotUseAReadyAggregate() {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        for (boolean missing : List.of(true, false)) {
            var frames = missing ? in.trend().timeframes().subList(0,2) : in.trend().timeframes().stream().map(t ->
                    new TrendStateResult.TimeframeEvidence(t.timeframe(),t.weight(),NOW.minusSeconds(20*86400),t.receivedAt(),t.close(),t.candleCount(),t.excludedOpenCandles(),t.status(),t.state(),t.score(),t.coveragePercent(),t.contributions(),t.warnings())).toList();
            var trend = new TrendStateResult(NOW,"trend-v2.0","CLOSED_ONLY","UPTREND",65,"READY",100,"test",frames);
            assertThat(engine.analyze(new Inputs(NOW,in.market(),trend,in.derivatives(),in.environment(),false)).quality()).isEqualTo("INSUFFICIENT_DATA");
        }
    }
    @Test void duplicateMetricsAreNotCountedTwice() {
        var in = input("50","4","2","NO_STRONG_PATTERN");
        var domains = new java.util.ArrayList<>(in.environment().domains());
        domains.add(in.environment().domains().getFirst());
        var env = new EnvironmentContext(NOW,"environment-v1.0","READY",100,domains,List.of());
        var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),in.derivatives(),env,false));
        assertThat(result.areas().get(2).coveragePercent()).isZero();
        assertThat(result.risk()).isEqualTo("PARTIAL_UNKNOWN");
    }
    @Test void futureDerivativeReceiptCannotRaiseRisk() {
        var in = input("10","4","2","LONG_CROWDING");
        var providers = in.derivatives().providers().stream().map(p -> new DerivativesContext.ProviderContext(p.provider(),p.symbol(),p.status(),p.state(),
                NOW.plusSeconds(1),p.lastAttemptAt(),p.source(),p.openInterestBasis(),p.metrics(),p.evidence(),p.warnings(),
                p.priceOiState(),p.priceOiQuality(),p.fundingQuality(),p.riskSignals())).toList();
        var derivative = new DerivativesContext(NOW,"derivatives-v1.1","LONG_CROWDING","READY",100,"test",providers);
        var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),derivative,in.environment(),false));
        assertThat(result.risk()).isEqualTo("PARTIAL_UNKNOWN"); assertThat(result.areas().get(1).coveragePercent()).isZero();
    }
    @Test void fallingPriceAndLowMvrvAreAnExplicitConflictNotABuySignal() {
        var in = input("10","4","0.8","NO_STRONG_PATTERN");
        var result = engine.analyze(new Inputs(NOW,in.market(),trend("DOWNTREND",30),in.derivatives(),in.environment(),false));
        assertThat(result.direction()).isEqualTo("DOWNTREND");
        assertThat(result.conflicts()).anyMatch(c -> c.contains("하락 조건이 우세하지만 MVRV"));
    }

    @ParameterizedTest @CsvSource({"100.8,1020,-0.0005,CAUTION,NEGATIVE_FUNDING_EXTREME",
            "99.2,1020,0.0005,CAUTION,POSITIVE_FUNDING_EXTREME",
            "100.8,1020,0.0003,HIGH,POSITIVE_FUNDING_EXTREME",
            "99.2,1020,-0.0003,HIGH,NEGATIVE_FUNDING_EXTREME",
            "100.8,980,0.0005,HIGH,POSITIVE_FUNDING_EXTREME"})
    void independentFundingReachesCompositeAlongsidePriceOi(String price, String oi, String rate, String risk, String flag) {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        var d = new DerivativesEngine().analyze(Map.of("BINANCE_FUTURES", new DerivativesEngine.Observation(true,
                snapshot("BINANCE_FUTURES", price, oi, rate), NOW, null)), NOW, java.time.Duration.ofMinutes(3));
        var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),d,in.environment(),false));
        assertThat(result.risk()).isEqualTo(risk);
        assertThat(result.direction()).isEqualTo(in.trend().state());
        assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.areas().get(1).reasons()).anyMatch(r -> r.id().endsWith(flag));
        assertThat(result.areas().get(1).reasons()).anyMatch(r -> r.id().endsWith(":price-oi"));
    }

    @Test void unavailableFundingDoesNotMeanNoElevatedRiskAndPreservesDeleveraging() {
        var in = input("10","4","2","NO_STRONG_PATTERN");
        for (String oi : List.of("1020", "980")) {
            var valid = snapshot("BINANCE_FUTURES", "100.8", oi, "0.0004");
            var unknown = new DerivativesSnapshot(valid.provider(),valid.receivedAt(),valid.source(),valid.funding(),
                    valid.openInterestBtc(),valid.pricesUsdt(),valid.openInterestBasis());
            var d = new DerivativesEngine().analyze(Map.of("BINANCE_FUTURES",new DerivativesEngine.Observation(true,unknown,NOW,null)),NOW,java.time.Duration.ofMinutes(3));
            var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),d,in.environment(),false));
            assertThat(result.risk()).isEqualTo(oi.equals("980") ? "HIGH" : "PARTIAL_UNKNOWN");
            assertThat(result.areas().get(1).coveragePercent()).isEqualTo(25);
            assertThat(result.areas().get(1).reasons()).anyMatch(r -> r.text().contains("환산·경고 판단 보류"));
        }
    }

    @Test void duplicateRiskSignalsAreExplainedOnceAndNeverSummed() {
        var in = input("30","5","2","LONG_CROWDING");
        var d = in.derivatives();
        var providers = d.providers().stream().map(p -> new DerivativesContext.ProviderContext(p.provider(),p.symbol(),p.status(),p.state(),
                p.receivedAt(),p.lastAttemptAt(),p.source(),p.openInterestBasis(),p.metrics(),p.evidence(),p.warnings(),p.priceOiState(),
                p.priceOiQuality(),p.fundingQuality(),java.util.stream.Stream.concat(p.riskSignals().stream(),p.riskSignals().stream()).toList())).toList();
        var result = engine.analyze(new Inputs(NOW,in.market(),in.trend(),new DerivativesContext(NOW,d.ruleVersion(),d.state(),d.quality(),d.coveragePercent(),d.summary(),providers),in.environment(),false));
        assertThat(result.risk()).isEqualTo("HIGH");
        assertThat(result.areas().get(1).reasons().stream().map(CompositeRegimeContext.Reason::id)).doesNotHaveDuplicates();
    }

    @ParameterizedTest @CsvSource({
            "STRONG_UPTREND,80,상승 조건 우세(높음)", "UPTREND,60,상승 조건 우세",
            "SIDEWAYS,50,중립·조건 혼재", "DOWNTREND,20,하락 조건 우세", "STRONG_DOWNTREND,19,하락 조건 우세(높음)"})
    void directionWordingChangesWithoutChangingScoresCodesOrRisk(String state, int score, String label) {
        var in = input("20", "4", "2", "NO_STRONG_PATTERN");
        var source = trend(state, score);
        var result = engine.analyze(new Inputs(NOW, in.market(), source, in.derivatives(), in.environment(), false));
        assertThat(result.ruleVersion()).isEqualTo("composite-regime-v1.2");
        assertThat(result.direction()).isEqualTo(state);
        assertThat(result.inputs().trend()).isSameAs(source);
        assertThat(result.inputs().trend().score()).isEqualTo(score);
        assertThat(result.risk()).isEqualTo("CAUTION");
        assertThat(result.quality()).isEqualTo("READY");
        assertThat(result.summary()).startsWith(label + " ·").doesNotContain("강한");
        assertThat(result.areas().getFirst().summary()).contains("변화 크기·성공확률 아님");
        assertThat(result.areas().getFirst().reasons()).allMatch(r -> r.text().contains("방향 점수 " + score + "점"));
        assertThat(result.warnings()).anyMatch(w -> w.contains("0이 하락 쪽") && w.contains("단순 일치 개수"));
    }
}
