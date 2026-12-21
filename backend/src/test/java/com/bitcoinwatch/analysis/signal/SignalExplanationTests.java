package com.bitcoinwatch.analysis.signal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.TechnicalIndicators;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.analysis.regime.CompositeRegimeEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceResult;
import com.bitcoinwatch.analysis.structure.SupportResistanceZone;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.environment.EnvironmentContext;
import com.bitcoinwatch.market.environment.EnvironmentContext.Metric;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class SignalExplanationTests {
    static final Instant AT = SignalEngineTests.AT;
    static BigDecimal n(String value) { return new BigDecimal(value); }
    final List<SignalEngine.Bar> bars = new SignalEngineTests().bars();
    final ObjectMapper json = new ObjectMapper();

    DerivativesContext.ProviderContext provider(String id, String fundingQuality, String funding, List<DerivativesContext.RiskSignal> flags) {
        var metrics = new DerivativesContext.Metrics(AT.minusSeconds(3900), AT.minusSeconds(300), n("100"), n("1000"), n("100000"),
                n("0.8"), n("2"), AT.minusSeconds(3600), n("0.06"), n("4"), n(funding));
        return new DerivativesContext.ProviderContext(id, "BTCUSDT", "PARTIAL", "UNTRUSTED_STATE", AT, AT,
                "https://example.test/" + id, "SINGLE_SIDE", metrics, List.of(), List.of("정산 주기 검증 안내"), "BUILDUP_UP", "READY", fundingQuality, flags);
    }
    Metric metric(String id, String provider, String value) {
        return new Metric(id, id, provider, "https://example.test/" + id, "READY", n(value), id.equals("YIELD_10Y") ? "%" : "지수",
                AT.minusSeconds(600), AT.minusSeconds(60), AT, AT, null, "fixture", "fixture", List.of());
    }
    CompositeRegimeContext.Inputs inputs(boolean missingFunding, String vix, String yield) {
        var frames = List.of("4h", "1d", "1w").stream().map(tf -> new TrendStateResult.TimeframeEvidence(tf,
                Map.of("4h",25,"1d",45,"1w",30).get(tf), AT.minusSeconds(3600), AT, n("100"), 250, 1, "READY", "UPTREND", 65, 100, List.of(), List.of())).toList();
        var trend = new TrendStateResult(AT, "trend-v2.1", "CLOSED_ONLY", "UPTREND", 65, "READY", 100, "fixture", frames);
        var derivative = new DerivativesContext(AT, "derivatives-v1.1", "fixture", "READY", 100, "fixture", List.of(
                provider("BINANCE_FUTURES", "READY", "0.01", List.of()), provider("BYBIT", missingFunding ? "INTERVAL_UNVERIFIED" : "READY", "0.01", List.of())));
        var environment = new EnvironmentContext(AT, "environment-v1.0", "READY", 100, List.of(
                new EnvironmentContext.Domain("MACRO", "거시", "READY", 100, "fixture", List.of(metric("VIX", "CBOE", vix), metric("YIELD_10Y", "US_TREASURY", yield))),
                new EnvironmentContext.Domain("CRYPTO", "시장", "READY", 100, "fixture", List.of(metric("BTC_DOMINANCE", "COINGECKO", "58"), metric("ETH_DOMINANCE", "COINGECKO", "12"), metric("MARKET_CAP", "COINGECKO", "1000000"), metric("VOLUME_24H", "COINGECKO", "10000"))),
                new EnvironmentContext.Domain("ONCHAIN", "온체인", "READY", 100, "fixture", List.of(metric("MVRV", "COINMETRICS", "2"), metric("ACTIVE_ADDRESSES", "COINMETRICS", "123"), metric("TRANSACTIONS", "COINMETRICS", "456")))), List.of());
        return new CompositeRegimeContext.Inputs(AT, SignalEngine.MARKET, trend, derivative, environment, false);
    }
    CompositeRegimeContext context(boolean missingFunding, String vix, String yield) { return new CompositeRegimeEngine().analyze(inputs(missingFunding, vix, yield)); }
    SignalEngine engine(boolean alignment, String rsi, boolean resistance) {
        var ta = mock(TechnicalIndicatorEngine.class);
        when(ta.calculate(anyList())).thenReturn(new TechnicalIndicators(n(alignment ? "1000" : "2000"), n("900"), n("850"), n("800"), n("1000"), n("950"),
                n(rsi), n("2"), n("1"), n("1"), n("20"), n("1000"), n("1100"), n("900"), n("100"), n("100")));
        var zones = mock(SupportResistanceEngine.class);
        var price = bars.getLast().prices().close();
        var support = zone(price.subtract(n("15")), price.subtract(n("10")));
        var upper = zone(price.add(n(resistance ? "10" : "100")), price.add(n(resistance ? "15" : "110")));
        when(zones.analyze(anyList(), any(), any())).thenReturn(new SupportResistanceResult(AT, price, List.of(support), List.of(upper)));
        return new SignalEngine(ta, zones);
    }
    SupportResistanceZone zone(BigDecimal low, BigDecimal high) {
        return new SupportResistanceZone(null, low, high, low, 50, null, n("1"), 2, AT, AT, AT, null, List.of(), List.of());
    }
    SignalEngine.Result example() { return engine(true, "50", true).evaluate(bars, context(true, "19", "4.8")); }
    SignalExplanation.CoverageArea area(SignalExplanation x, String id) { return x.coverageAreas().stream().filter(a -> a.id().equals(id)).findFirst().orElseThrow(); }

    @Test void actualNinetyFivePercentAndJointFiftyNineCapsExplainWithoutChangingScoreOrHash() {
        var regime = context(true, "19", "4.8");
        var r = engine(true, "50", true).evaluate(bars, regime);
        var x = r.explanation();
        assertThat(r.regimeCoveragePercent()).isEqualTo(95);
        assertThat(x.coverageAreas()).extracting(SignalExplanation.CoverageArea::coveragePercent).containsExactly(100, 75, 100, 100, 100);
        assertThat(x.coverageAreas()).allMatch(a -> a.weightPercent() == 20);
        assertThat(x.coverageAreas().stream().mapToInt(SignalExplanation.CoverageArea::coveragePercent).sum() / 5).isEqualTo(r.regimeCoveragePercent());
        var missing = area(x, "DERIVATIVES").items().stream().filter(i -> i.status().equals("EXCLUDED")).toList();
        assertThat(missing).hasSize(1); assertThat(missing.getFirst().id()).isEqualTo("DERIVATIVES:BYBIT:FUNDING");
        assertThat(missing.getFirst().detail()).contains("INTERVAL_UNVERIFIED", "정산 주기", "BYBIT");
        assertThat(x.riskItems()).anyMatch(i -> i.id().equals("MACRO:YIELD_10Y") && i.observed().contains("4.8") && i.criterion().contains("4.5%") && i.status().equals("CAUTION"));
        assertThat(x.riskItems()).anyMatch(i -> i.id().equals("MACRO:VIX") && i.status().equals("NO_ELEVATED_FLAG"));
        assertThat(r.technicalSubtotal()).isEqualTo(100); assertThat(r.score()).isEqualTo(59); assertThat(r.state()).isEqualTo("RISK");
        assertThat(x.scoreCeiling()).isEqualTo(59); assertThat(x.scoreReduction()).isEqualTo(41);
        assertThat(x.scoreLimits().stream().filter(SignalExplanation.ScoreLimit::binding).map(SignalExplanation.ScoreLimit::id)).containsExactly("REGIME_PARTIAL", "REGIME_CAUTION");
        var near = x.scoreLimits().stream().filter(l -> l.id().equals("RESISTANCE_NEAR")).findFirst().orElseThrow();
        assertThat(near.binding()).isFalse(); assertThat(near.ceiling()).isEqualTo(69); assertThat(near.observed()).contains("ATR14 20", "거리 10", "0.5 ATR");
        assertThat(r.ruleVersion()).isEqualTo(SignalEngine.VERSION); assertThat(x.asOf()).isEqualTo(r.asOf()); assertThat(x.regimeSnapshotId()).isEqualTo(r.regimeSnapshotId());
        assertThat(r.inputHash()).isEqualTo(SignalEngine.hash(SignalEngine.VERSION + regime.snapshotId() + bars));
    }
    @Test void activeCapDoesNotInventReductionOrBindingWhenRawIsAlreadyBelowCeiling() {
        var r = engine(false, "80", true).evaluate(bars, context(true, "19", "4.8"));
        assertThat(r.technicalSubtotal()).isEqualTo(55); assertThat(r.score()).isEqualTo(55); assertThat(r.state()).isEqualTo("RISK");
        assertThat(r.explanation().scoreCeiling()).isEqualTo(59); assertThat(r.explanation().scoreReduction()).isZero();
        assertThat(r.explanation().scoreLimits()).noneMatch(SignalExplanation.ScoreLimit::binding);
        assertThat(r.explanation().scoreLimits()).anyMatch(l -> l.id().equals("RSI_OVERHEAT") && l.observed().contains("80"));
    }
    @Test void fullEvidenceNormalRiskHasNoInventedCapsAndHighRiskUsesTwentyNine() {
        var normal = engine(true, "50", false).evaluate(bars, context(false, "19", "4.4"));
        assertThat(normal.score()).isEqualTo(100); assertThat(normal.explanation().scoreCeiling()).isEqualTo(100);
        assertThat(normal.explanation().scoreLimits()).isEmpty(); assertThat(normal.explanation().scoreReduction()).isZero();
        var high = engine(true, "50", false).evaluate(bars, context(false, "30", "4.4"));
        assertThat(high.score()).isEqualTo(29); assertThat(high.explanation().scoreCeiling()).isEqualTo(29);
        assertThat(high.explanation().riskItems()).anyMatch(i -> i.id().equals("MACRO:VIX") && i.status().equals("HIGH"));
    }
    @Test void heldPreservesAvailableSubtotalButNeverPretendsZeroScoreOrBinding() {
        var gate = engine(true, "50", true).evaluate(bars, context(true, "19", "4.4"));
        assertThat(gate.state()).isEqualTo("HELD"); assertThat(gate.technicalSubtotal()).isEqualTo(100); assertThat(gate.score()).isNull();
        assertThat(gate.explanation().scoreCeiling()).isNull(); assertThat(gate.explanation().scoreReduction()).isNull();
        assertThat(gate.explanation().scoreLimits()).singleElement().satisfies(l -> { assertThat(l.ceiling()).isNull(); assertThat(l.binding()).isFalse(); });
        var candles = engine(true, "50", true).evaluate(bars.subList(0, 199), context(false, "19", "4.4"));
        assertThat(candles.score()).isNull(); assertThat(candles.technicalSubtotal()).isNull();
        assertThat(candles.explanation().scoreLimits().getFirst().observed()).contains("199개");
    }
    @Test void invalidAndDuplicateMacroInputsNeverMasqueradeAsNormalRisk() {
        for (String reason : List.of("STALE", "FUTURE", "WRONG_PROVIDER", "DUPLICATE")) {
            var input = inputs(false, "50", "4.4"); var original = input.environment(); var old = original.domains().getFirst().metrics().getFirst();
            var changed = new Metric(old.id(), old.label(), reason.equals("WRONG_PROVIDER") ? "UNTRUSTED" : old.provider(), old.source(), "READY", old.value(), old.unit(),
                    reason.equals("STALE") ? AT.minusSeconds(8 * 86400L) : old.periodStart(), reason.equals("STALE") ? AT.minusSeconds(8 * 86400L) : old.periodEnd(),
                    reason.equals("FUTURE") ? AT.plusSeconds(1) : old.receivedAt(), old.lastAttemptAt(), null, "fixture", "fixture", List.of());
            var macro = new ArrayList<>(List.of(changed, original.domains().getFirst().metrics().get(1))); if (reason.equals("DUPLICATE")) macro.add(changed);
            var domains = new ArrayList<>(original.domains()); domains.set(0, new EnvironmentContext.Domain("MACRO", "거시", "READY", 100, "fixture", macro));
            var env = new EnvironmentContext(AT, original.ruleVersion(), "READY", 100, domains, List.of());
            var regime = new CompositeRegimeEngine().analyze(new CompositeRegimeContext.Inputs(AT, input.market(), input.trend(), input.derivatives(), env, false));
            var x = engine(true, "50", false).evaluate(bars, regime).explanation();
            assertThat(area(x, "MACRO").coveragePercent()).isEqualTo(50);
            assertThat(area(x, "MACRO").items().getFirst().status()).isEqualTo("EXCLUDED");
            assertThat(x.riskItems()).noneMatch(i -> i.id().equals("MACRO:VIX"));
            assertThat(regime.risk()).isEqualTo("PARTIAL_UNKNOWN");
        }
    }
    @Test void derivativeRiskUsesValidatedEightHourRateAndDeduplicatesInsteadOfTrustingRawSeverity() {
        var input = inputs(false, "19", "4.4");
        var flag = new DerivativesContext.RiskSignal("one", "POSITIVE_FUNDING_EXTREME", "HIGH", AT.minusSeconds(3600), List.of());
        var impossible = new DerivativesContext.RiskSignal("two", "DELEVERAGING", "HIGH", AT.minusSeconds(300), List.of());
        for (String funding : List.of("0.01", "0.03")) {
            var d = new DerivativesContext(AT, "derivatives-v1.1", "HIGH", "READY", 100, "fixture", List.of(
                    provider("BINANCE_FUTURES", "READY", funding, List.of(flag, flag, impossible)), provider("BYBIT", "READY", "0.01", List.of())));
            var regime = new CompositeRegimeEngine().analyze(new CompositeRegimeContext.Inputs(AT, input.market(), input.trend(), d, input.environment(), false));
            var x = engine(true, "50", false).evaluate(bars, regime).explanation();
            var risk = x.riskItems().stream().filter(i -> i.id().startsWith("DERIVATIVES:")).toList();
            if (funding.equals("0.01")) { assertThat(risk).isEmpty(); assertThat(regime.risk()).isEqualTo("NO_ELEVATED_FLAG"); }
            else { assertThat(risk).hasSize(1); assertThat(risk.getFirst().status()).isEqualTo("CAUTION"); assertThat(risk.getFirst().observed()).contains("0.03%"); }
        }
    }
    @Test void oldSnapshotAndOldConstructorDoNotInventSpecificMissingSources() {
        var r = engine(true, "50", true).evaluate(bars, new SignalEngineTests().regime("PARTIAL", "CAUTION"));
        assertThat(r.explanation().coverageAreas()).isEmpty();
        assertThat(r.explanation().riskItems()).singleElement().satisfies(i -> assertThat(i.status()).isEqualTo("UNAVAILABLE"));
        var old = new SignalEngine.Result(r.ruleVersion(), r.mode(), r.market(), r.timeframe(), r.asOf(), r.inputHash(), r.regimeSnapshotId(), r.state(), r.score(), r.technicalSubtotal(),
                r.quality(), r.regimeCoveragePercent(), r.regimeRisk(), r.candleThrough(), r.candleCount(), r.evidence(), r.limitations(), r.notes());
        assertThat(old.explanation()).isNull();
    }
    @Test void detailsPreserveTinyNonzeroPricesAndExactRiskThresholdSides() {
        assertThat(SignalExplanationFactory.number(n("0.00000001"))).isEqualTo("0.00000001");
        assertThat(SignalExplanationFactory.number(n("0.00000000000000003"))).isEqualTo("0.00000000000000003");
        assertThat(SignalExplanationFactory.number(n("19.9999999"))).isEqualTo("19.9999999");
        var below = engine(true, "50", false).evaluate(bars, context(false, "19.9999999", "4.4999999"));
        assertThat(below.regimeRisk()).isEqualTo("NO_ELEVATED_FLAG");
        assertThat(below.explanation().riskItems()).anyMatch(i -> i.id().equals("MACRO:VIX") && i.observed().startsWith("19.9999999 ") && i.status().equals("NO_ELEVATED_FLAG"));
        assertThat(below.explanation().riskItems()).anyMatch(i -> i.id().equals("MACRO:YIELD_10Y") && i.observed().startsWith("4.4999999 "));
    }
    @Test void partialTrendExplainsMissingContributionInsteadOfTreatingReadyHorizonAsFullyAvailable() {
        var input = inputs(false, "19", "4.4");
        var frames = input.trend().timeframes().stream().map(t -> !t.timeframe().equals("4h") ? t : new TrendStateResult.TimeframeEvidence(
                t.timeframe(), t.weight(), t.asOf(), t.receivedAt(), t.close(), t.candleCount(), t.excludedOpenCandles(), "PARTIAL", t.state(), t.score(), 80,
                List.of(new TrendStateResult.Contribution("structure", "고점·저점 구조", null, 10, null, "", "확정 고점·저점이 각각 2개 필요")),
                List.of("고점·저점 구조 근거 부족 · 가감하지 않음"))).toList();
        var trend = new TrendStateResult(AT, input.trend().ruleVersion(), "CLOSED_ONLY", "UPTREND", 65, "PARTIAL", 95, "fixture", frames);
        var regime = new CompositeRegimeEngine().analyze(new CompositeRegimeContext.Inputs(AT, input.market(), trend, input.derivatives(), input.environment(), false));
        var x = engine(true, "50", false).evaluate(bars, regime).explanation();
        assertThat(area(x, "TREND").coveragePercent()).isEqualTo(95);
        assertThat(regime.coveragePercent()).isEqualTo(99);
        assertThat(area(x, "TREND").items()).anyMatch(i -> i.id().equals("TREND:4h") && i.detail().contains("고점·저점 구조 근거 부족"));
        var missing = area(x, "TREND").items().stream().filter(i -> i.id().equals("TREND:4h:CONTRIBUTION:structure")).findFirst().orElseThrow();
        assertThat(missing.status()).isEqualTo("EXCLUDED"); assertThat(missing.criterion()).contains("20%", "25%");
        assertThat(missing.detail()).contains("각각 2개", "0점 조건과 달라요");
    }
    @Test void altPolicyRetainsBaseRiskAndMakesLowestCapBindingWithHeldKeptNull() {
        var fixtures = new AltSignalPolicyTests();
        var base = example();
        var alt = fixtures.policy.apply(base, fixtures.market, bars, fixtures.view("READY", "-2", "999"), fixtures.view("READY", "0", "1000000"), "READY", false);
        assertThat(alt.score()).isEqualTo(59); assertThat(alt.technicalSubtotal()).isEqualTo(100);
        assertThat(alt.explanation().scoreLimits().stream().filter(SignalExplanation.ScoreLimit::binding).map(SignalExplanation.ScoreLimit::id))
                .containsExactly("REGIME_PARTIAL", "REGIME_CAUTION", "ALT_TURNOVER_LOW");
        assertThat(alt.explanation().scoreLimits()).anyMatch(l -> l.id().equals("ALT_RELATIVE_WEAK") && !l.binding() && l.observed().contains("-2%"));
        var held = fixtures.policy.apply(base, fixtures.market, bars, fixtures.view("READY", "-2", "999"), fixtures.view("READY", "0", "1000000"), "LOADING", true);
        assertThat(held.score()).isNull(); assertThat(held.explanation().scoreCeiling()).isNull(); assertThat(held.explanation().scoreReduction()).isNull();
        assertThat(held.explanation().scoreLimits()).noneMatch(SignalExplanation.ScoreLimit::binding);
        assertThat(held.explanation().scoreLimits()).anyMatch(l -> l.id().equals("ALT_EXCHANGE_CAUTION") && l.ceiling() == null);
    }
    @Test void realSerializedResultsAreSavedForFrontendContractChecks() throws Exception {
        var output = Path.of("target", "signal-explanation-fixtures"); Files.createDirectories(output);
        var samples = Map.of("risk95", example(), "normal", engine(true, "50", false).evaluate(bars, context(false, "19", "4.4")),
                "held", engine(true, "50", true).evaluate(bars, context(true, "19", "4.4")), "legacyInputs", engine(true, "50", true).evaluate(bars, new SignalEngineTests().regime("PARTIAL", "CAUTION")));
        for (var e : samples.entrySet()) {
            String encoded = json.writeValueAsString(e.getValue());
            assertThat(json.readValue(encoded, SignalEngine.Result.class)).isEqualTo(e.getValue());
            Files.writeString(output.resolve(e.getKey() + ".json"), encoded);
        }
    }
}
