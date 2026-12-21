package com.bitcoinwatch.analysis.structure;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.TrendStateEngine.Candle;
import com.bitcoinwatch.analysis.structure.TrendStateResult.Contribution;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TrendStateEngineTests {
    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private final TrendStateEngine engine = new TrendStateEngine();

    @Test
    void risingAndFallingSwingStructureContributeSeparatelyFromMovingAverages() {
        var rising = engine.analyze(fixture(1), NOW);
        var falling = engine.analyze(fixture(-1), NOW);
        assertThat(rising.state()).isEqualTo("STRONG_UPTREND");
        assertThat(falling.state()).isEqualTo("STRONG_DOWNTREND");
        assertThat(part(rising, "structure").points()).isEqualTo(10);
        assertThat(part(falling, "structure").points()).isEqualTo(-10);
        assertThat(rising.coveragePercent()).isEqualTo(100);
    }

    @Test
    void missingHistoryIsNotNeutralAndMissingHorizonIsNotReweightedAway() {
        var empty = engine.analyze(Map.of(), NOW);
        assertThat(empty.score()).isNull();
        assertThat(empty.state()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(empty.timeframes()).hasSize(3);
        var data = fixture(1);
        data.remove("1w");
        var partial = engine.analyze(data, NOW);
        assertThat(partial.score()).isNull();
        assertThat(partial.coveragePercent()).isEqualTo(70);
    }

    @Test
    void requiresTwoHundredCompletedBars() {
        var data = fixture(1);
        data.replaceAll((tf, bars) -> bars.subList(51, bars.size()));
        assertThat(engine.analyze(data, NOW).score()).isNull();
        data = fixture(1);
        data.replaceAll((tf, bars) -> bars.subList(50, bars.size()));
        assertThat(engine.analyze(data, NOW).score()).isNotNull();
    }

    @Test
    void excludesOpenFutureAndNotYetReceivedCandlesWithoutChangingScores() {
        var data = fixture(1);
        var baseline = engine.analyze(data, NOW);
        var bars = new ArrayList<>(data.get("4h"));
        var last = bars.getLast();
        var enormous = new PriceBar(last.bar().openTime().plus(Duration.ofHours(4)),
                BigDecimal.TEN, new BigDecimal("9999999"), BigDecimal.ONE, new BigDecimal("999999"), BigDecimal.TEN);
        bars.add(new Candle(enormous, NOW.plus(Duration.ofHours(4)), false, NOW));
        data.put("4h", bars);
        var provisional = engine.analyze(data, NOW);
        assertThat(provisional.score()).isEqualTo(baseline.score());
        assertThat(provisional.timeframes().getFirst().contributions()).isEqualTo(baseline.timeframes().getFirst().contributions());
        assertThat(provisional.timeframes().getFirst().movement()).isEqualTo(baseline.timeframes().getFirst().movement());
        assertThat(provisional.timeframes().getFirst().excludedOpenCandles()).isEqualTo(1);
        bars.set(bars.size() - 1, new Candle(enormous, NOW.plusSeconds(1), true, NOW));
        assertThat(engine.analyze(data, NOW).score()).isEqualTo(baseline.score());
        assertThat(engine.analyze(data, NOW).timeframes().getFirst().movement()).isEqualTo(baseline.timeframes().getFirst().movement());
        bars.set(bars.size() - 1, new Candle(enormous, NOW, true, NOW.plusSeconds(1)));
        assertThat(engine.analyze(data, NOW)).isEqualTo(baseline);
    }

    @Test
    void staleAndGappedHistorySuppressesClassification() {
        assertThat(engine.analyze(fixture(1), NOW.plus(Duration.ofDays(8))).score()).isNull();
        var data = fixture(1);
        var bars = new ArrayList<>(data.get("1d"));
        bars.remove(100);
        data.put("1d", bars);
        var result = engine.analyze(data, NOW);
        assertThat(result.score()).isNull();
        assertThat(result.timeframes().get(1).status()).isEqualTo("GAPPED");
    }

    @Test
    void equalMovingAveragesDoNotEarnBullishPoints() {
        var data = fixture(0);
        data.replaceAll((tf, bars) -> bars.stream().map(c -> new Candle(
                new PriceBar(c.bar().openTime(), BigDecimal.valueOf(100), BigDecimal.valueOf(101),
                        BigDecimal.valueOf(99), BigDecimal.valueOf(100), BigDecimal.TEN),
                c.closeTime(), true, c.receivedAt())).toList());
        var result = engine.analyze(data, NOW);
        assertThat(result.state()).isEqualTo("SIDEWAYS");
        assertThat(result.score()).isEqualTo(50);
        assertThat(part(result, "structure").points()).isNull();
        assertThat(result.quality()).isEqualTo("PARTIAL");
        assertThat(result.coveragePercent()).isEqualTo(80);
    }

    @Test
    void volumeUsesPreviousTwentyBarsAndLowVolumeSoftensTheTrend() {
        var data = fixture(1);
        mutateLast(data, BigDecimal.valueOf(20), false);
        var high = engine.analyze(data, NOW);
        assertThat(part(high, "volume").value()).isEqualByComparingTo("2");
        assertThat(part(high, "volume").points()).isEqualTo(5);
        mutateLast(data, BigDecimal.valueOf(5), false);
        assertThat(part(engine.analyze(data, NOW), "volume").points()).isEqualTo(-5);
    }

    @Test
    void atrExpansionAttenuatesBothDirectionsRatherThanAssumingBearishness() {
        var rising = fixture(1);
        mutateLast(rising, BigDecimal.TEN, true);
        assertThat(part(engine.analyze(rising, NOW), "atr").points()).isEqualTo(-5);
        var falling = fixture(-1);
        mutateLast(falling, BigDecimal.TEN, true);
        assertThat(part(engine.analyze(falling, NOW), "atr").points()).isEqualTo(5);
    }

    @Test
    void zeroVolumeAndZeroAtrRemainUnavailableInsteadOfDividingByZero() {
        var data = fixture(0);
        data.replaceAll((tf, bars) -> bars.stream().map(c -> new Candle(
                new PriceBar(c.bar().openTime(), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO),
                c.closeTime(), true, c.receivedAt())).toList());
        var result = engine.analyze(data, NOW);
        assertThat(part(result, "volume").points()).isNull();
        assertThat(part(result, "atr").points()).isNull();
        assertThat(result.score()).isEqualTo(50);
        assertThat(result.coveragePercent()).isEqualTo(60);
    }

    @Test
    void breakdownReconcilesAndSnapshotIsDeterministic() {
        var data = fixture(1);
        var result = engine.analyze(data, NOW);
        assertThat(engine.analyze(data, NOW)).isEqualTo(result);
        result.timeframes().forEach(e -> {
            assertThat(e.score()).isEqualTo(50 + e.contributions().stream()
                    .filter(p -> p.points() != null).mapToInt(Contribution::points).sum());
            assertThat(e.contributions().stream().map(Contribution::id)).doesNotHaveDuplicates();
            assertThat(e.asOf()).isBeforeOrEqualTo(NOW);
        });
        assertThat(result.score()).isEqualTo((int) Math.round(result.timeframes().stream()
                .mapToDouble(e -> e.score() * e.weight() / 100.0).sum()));
    }

    @ParameterizedTest
    @CsvSource({"0,STRONG_DOWNTREND", "19,STRONG_DOWNTREND", "20,DOWNTREND", "39,DOWNTREND",
            "40,SIDEWAYS", "59,SIDEWAYS", "60,UPTREND", "79,UPTREND", "80,STRONG_UPTREND", "100,STRONG_UPTREND"})
    void classificationBoundaries(int score, String expected) {
        assertThat(TrendStateEngine.classify(score)).isEqualTo(expected);
    }

    private Contribution part(TrendStateResult result, String id) {
        return result.timeframes().getFirst().contributions().stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }

    private Map<String, List<Candle>> fixture(int direction) {
        Map<String, List<Candle>> data = new LinkedHashMap<>();
        Map.of("4h", 4, "1d", 24, "1w", 168).forEach((tf, hours) -> data.put(tf,
                IntStream.range(0, 250).mapToObj(i -> {
                    Instant close = NOW.minusSeconds(60).minus(Duration.ofHours((249L - i) * hours));
                    double price = 1000 + direction * i + Math.sin(i * Math.PI / 5) * 8;
                    PriceBar bar = new PriceBar(close.minus(Duration.ofHours(hours)), decimal(price - direction),
                            decimal(price + 2), decimal(price - 2), decimal(price), BigDecimal.TEN);
                    return new Candle(bar, close, true, close.plusMillis(1));
                }).toList()));
        return data;
    }

    private void mutateLast(Map<String, List<Candle>> data, BigDecimal volume, boolean shock) {
        data.replaceAll((tf, original) -> {
            var bars = new ArrayList<>(original);
            Candle c = bars.getLast();
            PriceBar b = c.bar();
            bars.set(bars.size() - 1, new Candle(new PriceBar(b.openTime(), b.open(),
                    shock ? b.high().add(BigDecimal.valueOf(500)) : b.high(),
                    shock ? b.low().subtract(BigDecimal.valueOf(500)) : b.low(), b.close(), volume),
                    c.closeTime(), true, c.receivedAt()));
            return bars;
        });
    }

    private BigDecimal decimal(double value) { return BigDecimal.valueOf(value); }
}
