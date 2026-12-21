package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.bitcoinwatch.market.derivatives.DerivativesEngine.Observation;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DerivativesEngineTests {
    private static final Instant NOW = Instant.parse("2026-09-08T12:01:00Z");
    private static final Instant END = Instant.parse("2026-09-08T12:00:00Z");
    private final DerivativesEngine engine = new DerivativesEngine();

    @ParameterizedTest
    @CsvSource({"0.5,1,0.03,LONG_CROWDING", "-0.5,1,-0.03,SHORT_CROWDING", "1,-1,0.04,DELEVERAGING",
            "-1,-1,-0.04,DELEVERAGING", "0.5,1,0.029,BUILDUP_UP", "-0.5,1,-0.029,BUILDUP_DOWN",
            "0,0,0.03,POSITIVE_FUNDING_EXTREME", "0,0,-0.03,NEGATIVE_FUNDING_EXTREME", "0.49,0.99,0.01,NO_STRONG_PATTERN"})
    void classifiesExplainablePatternsAtExactBoundaries(String price, String oi, String rate, String expected) {
        assertThat(DerivativesEngine.classify(decimal(price), decimal(oi), decimal(rate))).isEqualTo(expected);
    }

    @Test
    void normalizesFundingAndUsesSameOneHourWindowForPriceAndOi() {
        var result = analyze(Map.of("BINANCE_FUTURES", observation(snapshot("BINANCE_FUTURES"))));
        var p = result.providers().getFirst();
        assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.coveragePercent()).isEqualTo(50);
        assertThat(p.state()).isEqualTo("LONG_CROWDING");
        assertThat(p.metrics().windowStart()).isEqualTo(END.minusSeconds(3600));
        assertThat(p.metrics().fundingRatePercent()).isEqualByComparingTo("0.04");
        assertThat(p.metrics().fundingRate8hPercent()).isEqualByComparingTo("0.04");
        assertThat(p.metrics().fundingIntervalHours()).isEqualByComparingTo("8");
        assertThat(p.metrics().priceChangePercent()).isEqualByComparingTo("1");
        assertThat(p.metrics().openInterestChangePercent()).isEqualByComparingTo("2");
        assertThat(p.metrics().openInterestNotionalUsdt()).isEqualByComparingTo("10302");
    }

    @Test
    void oneProviderFailureDoesNotEraseOtherProviderAndCachedFailureIsNotTrusted() {
        var result = analyze(Map.of("BINANCE_FUTURES", observation(snapshot("BINANCE_FUTURES")),
                "BYBIT", new Observation(true, snapshot("BYBIT"), NOW, "HTTP 403")));
        assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.state()).isEqualTo("LONG_CROWDING");
        assertThat(result.providers().get(1).status()).isEqualTo("ERROR");
        assertThat(result.providers().get(1).state()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(result.providers().get(1).metrics()).isNotNull();
    }

    @Test
    void unavailableIsNotNeutralAndDisabledIsExplicit() {
        var result = analyze(Map.of());
        assertThat(result.state()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(result.coveragePercent()).isZero();
        assertThat(result.providers()).allMatch(p -> p.status().equals("DISABLED"));
    }

    @Test
    void staleReceptionOrOldOiOrFutureReceptionCannotProduceCurrentInterpretation() {
        var original = snapshot("BINANCE_FUTURES");
        var stale = copy(original, NOW.minusSeconds(181), original.funding(), original.openInterestBtc(), original.pricesUsdt());
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(stale))).providers().getFirst().status()).isEqualTo("STALE");
        var future = copy(original, NOW.plusSeconds(1), original.funding(), original.openInterestBtc(), original.pricesUsdt());
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(future))).state()).isEqualTo("INSUFFICIENT_DATA");
        var oldOi = copy(original, NOW, original.funding(), original.openInterestBtc().stream()
                .map(p -> new Point(p.at().minusSeconds(1200), p.value())).toList(), original.pricesUsdt());
        var oldResult = analyze(Map.of("BINANCE_FUTURES", observation(oldOi))).providers().getFirst();
        assertThat(oldResult.status()).isEqualTo("PARTIAL");
        assertThat(oldResult.priceOiQuality()).isEqualTo("STALE");
        assertThat(oldResult.fundingQuality()).isEqualTo("READY");
    }

    @Test
    void missingAlignedPriceOrZeroOiBaselineIsNotInterpolatedOrDividedByZero() {
        var original = snapshot("BINANCE_FUTURES");
        var missing = copy(original, NOW, original.funding(), original.openInterestBtc(), List.of(original.pricesUsdt().getLast()));
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(missing))).providers().getFirst().priceOiQuality()).isEqualTo("INSUFFICIENT_DATA");
        var zero = copy(original, NOW, original.funding(), List.of(new Point(END.minusSeconds(3600), BigDecimal.ZERO),
                original.openInterestBtc().getLast()), original.pricesUsdt());
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(zero))).providers().getFirst().metrics().openInterestChangePercent()).isNull();
    }

    @Test
    void irregularSettlementGapAndFutureFundingCannotBecomeAnEightHourRate() {
        var original = snapshot("BINANCE_FUTURES");
        var irregular = copy(original, NOW, List.of(new Point(END.minusSeconds(8000), decimal("0.0004")),
                new Point(END.minusSeconds(100), decimal("0.0004"))), original.openInterestBtc(), original.pricesUsdt());
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(irregular))).providers().getFirst().metrics().fundingRate8hPercent()).isNull();
        var future = copy(original, NOW, List.of(original.funding().getFirst(), new Point(NOW.plusSeconds(1), decimal("0.9"))),
                original.openInterestBtc(), original.pricesUsdt());
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(future))).providers().getFirst().metrics().fundingRate8hPercent()).isNull();
    }

    @Test
    void settlementMillisecondJitterIsRoundedButOneHourRatesAreScaled() {
        var original = snapshot("BINANCE_FUTURES");
        var oneHour = copy(original, NOW, List.of(new Point(END.minusSeconds(3600).plusMillis(4), decimal("0.00005")),
                new Point(END.plusMillis(2), decimal("0.00005"))), original.openInterestBtc(), original.pricesUsdt());
        oneHour = withSchedule(oneHour, 60);
        assertThat(analyze(Map.of("BINANCE_FUTURES", observation(oneHour))).providers().getFirst().metrics().fundingRate8hPercent()).isEqualByComparingTo("0.04");
    }

    @Test
    void contrastingProvidersProduceMixedContextAndSameSnapshotIsDeterministic() {
        var bybit = snapshot("BYBIT");
        bybit = copy(bybit, NOW, bybit.funding(), bybit.openInterestBtc(), List.of(new Point(END.minusSeconds(3600), decimal("100")), new Point(END, decimal("99"))));
        var observations = Map.of("BINANCE_FUTURES", observation(snapshot("BINANCE_FUTURES")), "BYBIT", observation(bybit));
        var result = analyze(observations);
        assertThat(result.state()).isEqualTo("MIXED");
        assertThat(result.quality()).isEqualTo("READY");
        assertThat(analyze(observations)).isEqualTo(result);
        assertThat(result.providers().stream().flatMap(p -> p.evidence().stream()).map(DerivativesContext.Evidence::id)).doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @CsvSource({"100.8,102,-0.0005,BUILDUP_UP,NEGATIVE_FUNDING_EXTREME",
            "99.2,102,0.0005,BUILDUP_DOWN,POSITIVE_FUNDING_EXTREME",
            "100.8,102,0.0003,LONG_CROWDING,POSITIVE_FUNDING_EXTREME",
            "99.2,102,-0.0003,SHORT_CROWDING,NEGATIVE_FUNDING_EXTREME",
            "100.8,98,0.0005,DELEVERAGING,POSITIVE_FUNDING_EXTREME",
            "99.2,98,-0.0005,DELEVERAGING,NEGATIVE_FUNDING_EXTREME"})
    void independentFundingWarningSurvivesEveryPriceOiPattern(String close, String oi, String rate, String state, String flag) {
        var base = snapshot("BINANCE_FUTURES");
        var input = copy(base, NOW, List.of(base.funding().getFirst(), new Point(base.funding().getLast().at(), decimal(rate))),
                List.of(base.openInterestBtc().getFirst(), new Point(END, decimal(oi))),
                List.of(base.pricesUsdt().getFirst(), new Point(END, decimal(close))));
        var result = analyze(Map.of("BINANCE_FUTURES", observation(input))).providers().getFirst();
        assertThat(result.state()).isEqualTo(state);
        assertThat(result.riskSignals()).anyMatch(s -> s.code().equals(flag) && s.severity().equals("CAUTION"));
        assertThat(result.riskSignals().stream().map(DerivativesContext.RiskSignal::id)).doesNotHaveDuplicates();
        assertThat(result.priceOiQuality()).isEqualTo("READY");
        assertThat(result.fundingQuality()).isEqualTo("READY");
    }

    @ParameterizedTest @CsvSource({"16", "24"})
    void missingEightHourSettlementsCannotHalveFundingOrHideUncertainty(int gapHours) {
        var base = snapshot("BINANCE_FUTURES");
        var last = base.funding().getLast();
        var input = copy(base, NOW, List.of(new Point(last.at().minusSeconds(gapHours * 3600L), decimal("0.0003")), last),
                base.openInterestBtc(), base.pricesUsdt());
        var result = analyze(Map.of("BINANCE_FUTURES", observation(input)));
        var p = result.providers().getFirst();
        assertThat(p.status()).isEqualTo("PARTIAL");
        assertThat(p.priceOiState()).isEqualTo("BUILDUP_UP");
        assertThat(p.fundingQuality()).isEqualTo("GAPPED_SETTLEMENTS");
        assertThat(p.metrics().fundingRatePercent()).isEqualByComparingTo("0.04");
        assertThat(p.metrics().fundingRate8hPercent()).isNull();
        assertThat(p.riskSignals()).isEmpty();
        assertThat(result.coveragePercent()).isEqualTo(25);
    }

    @Test
    void legacySnapshotKeepsRawValuesButCannotInventFundingMetadata() {
        var base = snapshot("BINANCE_FUTURES");
        var legacy = new DerivativesSnapshot(base.provider(), base.receivedAt(), base.source(), base.funding(),
                base.openInterestBtc(), base.pricesUsdt(), base.openInterestBasis());
        var p = analyze(Map.of("BINANCE_FUTURES", observation(legacy))).providers().getFirst();
        assertThat(p.fundingQuality()).isEqualTo("METADATA_UNAVAILABLE");
        assertThat(p.metrics().fundingRatePercent()).isEqualByComparingTo("0.04");
        assertThat(p.metrics().fundingRate8hPercent()).isNull();
        assertThat(p.priceOiQuality()).isEqualTo("READY");
    }

    private DerivativesContext analyze(Map<String, Observation> observations) { return engine.analyze(observations, NOW, Duration.ofMinutes(3)); }
    private Observation observation(DerivativesSnapshot snapshot) { return new Observation(true, snapshot, NOW, null); }
    private DerivativesSnapshot snapshot(String provider) {
        return withSchedule(new DerivativesSnapshot(provider, NOW, "https://example.test", List.of(
                new Point(END.minusSeconds(43200), decimal("0.0003")), new Point(END.minusSeconds(14400), decimal("0.0004"))),
                List.of(new Point(END.minusSeconds(3600), decimal("100")), new Point(END, decimal("102"))),
                List.of(new Point(END.minusSeconds(3600), decimal("100")), new Point(END, decimal("101"))), "SINGLE_SIDE"), 480);
    }
    private DerivativesSnapshot copy(DerivativesSnapshot original, Instant received, List<Point> funding, List<Point> oi, List<Point> prices) {
        return new DerivativesSnapshot(original.provider(), received, original.source(), funding, oi, prices, original.openInterestBasis(),
                original.fundingSchedules(), original.fundingMetadataStatus());
    }
    private DerivativesSnapshot withSchedule(DerivativesSnapshot snapshot, int minutes) {
        return new DerivativesSnapshot(snapshot.provider(), snapshot.receivedAt(), snapshot.source(), snapshot.funding(), snapshot.openInterestBtc(),
                snapshot.pricesUsdt(), snapshot.openInterestBasis(), List.of(new FundingSchedule(snapshot.provider(), "BTCUSDT", minutes,
                        "https://example.test/explicit-historical-fixture", NOW, NOW, END.minusSeconds(40 * 3600), END.plusSeconds(3600))), "READY");
    }
    private BigDecimal decimal(String value) { return new BigDecimal(value); }
}
