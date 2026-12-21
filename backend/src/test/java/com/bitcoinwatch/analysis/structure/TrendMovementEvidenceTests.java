package com.bitcoinwatch.analysis.structure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.TrendStateEngine.Candle;
import com.bitcoinwatch.analysis.structure.TrendStateResult.MovementEvidence;
import com.bitcoinwatch.analysis.structure.TrendStateResult.TimeframeEvidence;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class TrendMovementEvidenceTests {
    private static final Instant NOW = Instant.parse("2026-09-09T00:00:00Z");
    private static final MathContext MC = MathContext.DECIMAL128;
    private final TrendStateEngine engine = new TrendStateEngine();

    @Test void flatPricesHaveZeroMovementEvenWhenStructureEvidenceIsMissing() {
        var result = engine.analyze(linear("0", "2", "1"), NOW);
        assertThat(result.score()).isEqualTo(50);
        result.timeframes().forEach(frame -> {
            assertThat(frame.status()).isEqualTo("PARTIAL");
            assertThat(frame.coveragePercent()).isEqualTo(80);
            assertThat(frame.movement().status()).isEqualTo("READY");
            assertThat(frame.movement().closeChangePercent()).isZero();
            assertThat(frame.movement().ma120ChangePercent()).isZero();
            assertThat(frame.movement().ma120SlopeAtrPerBar()).isZero();
            assertThat(frame.movement().atr14()).isEqualByComparingTo("4");
        });
    }

    @Test void tinyAndLargeMovesKeepTheSameLegacyDirectionalScoreButDifferentMagnitude() {
        for (String direction : List.of("1", "-1")) {
            BigDecimal sign = new BigDecimal(direction);
            var tiny = engine.analyze(linear(sign.multiply(new BigDecimal("0.000000001")).toPlainString(), "2", "1"), NOW);
            var large = engine.analyze(linear(direction, "2", "1"), NOW);
            assertThat(tiny.score()).isEqualTo(sign.signum() > 0 ? 80 : 20);
            assertThat(tiny.score()).isEqualTo(large.score());
            assertThat(tiny.state()).isEqualTo(large.state());
            for (int i = 0; i < 3; i++) {
                var smallFrame = tiny.timeframes().get(i);
                var largeFrame = large.timeframes().get(i);
                assertThat(smallFrame.contributions().stream().map(TrendStateResult.Contribution::points).toList())
                        .isEqualTo(largeFrame.contributions().stream().map(TrendStateResult.Contribution::points).toList());
                assertThat(smallFrame.movement().closeChangePercent().signum()).isEqualTo(sign.signum());
                assertThat(smallFrame.movement().ma120ChangePercent().signum()).isEqualTo(sign.signum());
                assertThat(smallFrame.movement().closeChangePercent().abs()).isLessThan(largeFrame.movement().closeChangePercent().abs());
                assertThat(smallFrame.movement().ma120SlopeAtrPerBar().abs()).isLessThan(largeFrame.movement().ma120SlopeAtrPerBar().abs());
            }
        }
    }

    @Test void movementUsesExactlyTenIntervalsAndExposesActualCloseTimes() {
        var result = engine.analyze(linear("0.01", "2", "1"), NOW);
        var movement = result.timeframes().getFirst().movement();
        assertThat(movement.lookbackBars()).isEqualTo(10);
        assertThat(movement.to()).isEqualTo(NOW.minusSeconds(60));
        assertThat(movement.from()).isEqualTo(movement.to().minus(Duration.ofHours(40)));
        BigDecimal expectedClose = new BigDecimal("0.10").divide(new BigDecimal("10002.39"), MC).multiply(BigDecimal.valueOf(100));
        assertThat(movement.closeChangePercent()).isCloseTo(expectedClose, within(new BigDecimal("1E-29")));
        assertThat(movement.ma120SlopeAtrPerBar()).isEqualByComparingTo("0.0025");
        assertThat(result.timeframes().get(1).movement().from()).isEqualTo(movement.to().minus(Duration.ofDays(10)));
        assertThat(result.timeframes().get(2).movement().from()).isEqualTo(movement.to().minus(Duration.ofDays(70)));
    }

    @Test void percentageChangesAndAtrNormalizedSlopeArePriceScaleInvariant() {
        var ordinary = engine.analyze(linear("0.01", "2", "1"), NOW);
        for (String scale : List.of("1000", "0.01")) {
            var scaled = engine.analyze(linear("0.01", "2", scale), NOW);
            assertThat(scaled.score()).isEqualTo(ordinary.score());
            for (int i = 0; i < 3; i++) {
                var left = ordinary.timeframes().get(i).movement();
                var right = scaled.timeframes().get(i).movement();
                assertThat(right.closeChangePercent()).isEqualByComparingTo(left.closeChangePercent());
                assertThat(right.ma120ChangePercent()).isEqualByComparingTo(left.ma120ChangePercent());
                assertThat(right.ma120SlopeAtrPerBar()).isEqualByComparingTo(left.ma120SlopeAtrPerBar());
                assertThat(right.atr14()).isEqualByComparingTo(left.atr14().multiply(new BigDecimal(scale)));
            }
        }
    }

    @Test void sameClosesWithWiderRangesHaveSmallerNormalizedMovementWithoutChangingPoints() {
        var narrow = engine.analyze(linear("0.01", "2", "1"), NOW);
        var wide = engine.analyze(linear("0.01", "20", "1"), NOW);
        assertThat(wide.score()).isEqualTo(narrow.score());
        assertThat(wide.state()).isEqualTo(narrow.state());
        for (int i = 0; i < 3; i++) {
            var smallRange = narrow.timeframes().get(i).movement();
            var largeRange = wide.timeframes().get(i).movement();
            assertThat(largeRange.closeChangePercent()).isEqualByComparingTo(smallRange.closeChangePercent());
            assertThat(largeRange.ma120ChangePercent()).isEqualByComparingTo(smallRange.ma120ChangePercent());
            assertThat(largeRange.ma120SlopeAtrPerBar()).isEqualByComparingTo(smallRange.ma120SlopeAtrPerBar().divide(BigDecimal.TEN));
        }
    }

    @Test void zeroAtrSuppressesOnlyNormalizationAndDoesNotInventOrRemoveDirectionalPoints() {
        var result = engine.analyze(linear("0", "0", "1"), NOW);
        assertThat(result.score()).isEqualTo(50);
        result.timeframes().forEach(frame -> {
            assertThat(frame.movement().status()).isEqualTo("PARTIAL");
            assertThat(frame.movement().closeChangePercent()).isZero();
            assertThat(frame.movement().ma120ChangePercent()).isZero();
            assertThat(frame.movement().atr14()).isZero();
            assertThat(frame.movement().ma120SlopeAtrPerBar()).isNull();
            assertThat(frame.movement().explanation()).contains("ATR14가 0");
        });
    }

    @Test void insufficientStaleAndGappedBarsHoldAllMovementMetricsWithTheirOwnQuality() {
        var missing = engine.analyze(Map.of(), NOW);
        missing.timeframes().forEach(frame -> assertHeld(frame.movement(), "INSUFFICIENT_DATA"));
        var stale = engine.analyze(linear("0.01", "2", "1"), NOW.plus(Duration.ofDays(8)));
        stale.timeframes().forEach(frame -> assertHeld(frame.movement(), "STALE"));
        var data = linear("0.01", "2", "1");
        var bars = new ArrayList<>(data.get("4h"));
        bars.remove(100);
        data.put("4h", bars);
        var gapped = engine.analyze(data, NOW);
        assertHeld(gapped.timeframes().getFirst().movement(), "GAPPED");
        assertThat(gapped.timeframes().get(1).movement().status()).isEqualTo("READY");
    }

    @Test void legacyTimeframeConstructorAndStoredJsonDoNotFabricateMovement() {
        var old = new TimeframeEvidence("4h", 25, NOW, NOW, BigDecimal.TEN, 250, 0,
                "READY", "UPTREND", 65, 100, List.of(), List.of());
        assertHeld(old.movement(), "LEGACY_UNVERIFIED");
        var json = new ObjectMapper();
        var snapshot = json.readValue("""
                {"asOf":"2026-09-09T00:00:00Z","ruleVersion":"trend-v2.0","candlePolicy":"CLOSED_ONLY",
                "state":"UPTREND","score":65,"quality":"READY","coveragePercent":100,"summary":"old result",
                "timeframes":[{"timeframe":"4h","weight":25,"asOf":"2026-09-09T00:00:00Z",
                "receivedAt":"2026-09-09T00:00:00Z","close":100,"candleCount":250,"excludedOpenCandles":0,
                "status":"READY","state":"UPTREND","score":65,"coveragePercent":100,"contributions":[],"warnings":[]}]}
                """, TrendStateResult.class);
        assertThat(snapshot.score()).isEqualTo(65);
        assertThat(snapshot.ruleVersion()).isEqualTo("trend-v2.0");
        assertHeld(snapshot.timeframes().getFirst().movement(), "LEGACY_UNVERIFIED");
        var current = engine.analyze(linear("0.01", "2", "1"), NOW);
        assertThat(json.readValue(json.writeValueAsString(current), TrendStateResult.class)).isEqualTo(current);
    }

    @Test void extremeSmallMagnitudePreservesSignInRawExplanationValues() {
        var result = engine.analyze(linear("0.00000000000001", "2", "1"), NOW);
        assertThat(result.score()).isEqualTo(80);
        var movement = result.timeframes().getFirst().movement();
        assertThat(movement.closeChangePercent()).isPositive().isLessThan(new BigDecimal("0.000000000001"));
        assertThat(movement.ma120ChangePercent()).isPositive().isLessThan(new BigDecimal("0.000000000001"));
        assertThat(movement.ma120SlopeAtrPerBar()).isPositive().isLessThan(new BigDecimal("0.000000000001"));
        assertThat(result.summary()).contains("방향 조건", "움직임 크기", "상승 확률");
        assertThat(result.ruleVersion()).isEqualTo("trend-v2.1");
    }

    private void assertHeld(MovementEvidence movement, String status) {
        assertThat(movement.status()).isEqualTo(status);
        assertThat(movement.closeChangePercent()).isNull();
        assertThat(movement.ma120ChangePercent()).isNull();
        assertThat(movement.ma120SlopeAtrPerBar()).isNull();
        assertThat(movement.atr14()).isNull();
    }

    private Map<String, List<Candle>> linear(String stepValue, String spreadValue, String scaleValue) {
        BigDecimal step = new BigDecimal(stepValue), spread = new BigDecimal(spreadValue), scale = new BigDecimal(scaleValue);
        Map<String, List<Candle>> data = new LinkedHashMap<>();
        Map.of("4h", 4, "1d", 24, "1w", 168).forEach((timeframe, hours) -> data.put(timeframe,
                IntStream.range(0, 250).mapToObj(i -> {
                    Instant closeTime = NOW.minusSeconds(60).minus(Duration.ofHours((249L - i) * hours));
                    BigDecimal price = new BigDecimal("10000").add(step.multiply(BigDecimal.valueOf(i)));
                    PriceBar bar = new PriceBar(closeTime.minus(Duration.ofHours(hours)), price.multiply(scale),
                            price.add(spread).multiply(scale), price.subtract(spread).multiply(scale), price.multiply(scale), BigDecimal.TEN);
                    return new Candle(bar, closeTime, true, closeTime.plusMillis(1));
                }).toList()));
        return data;
    }
}
