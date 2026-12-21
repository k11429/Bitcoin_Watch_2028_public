package com.bitcoinwatch.analysis.structure;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import org.junit.jupiter.api.Test;

class SupportResistanceEngineTests {

    private final TechnicalIndicatorEngine indicatorEngine = new TechnicalIndicatorEngine();
    private final SupportResistanceEngine engine = new SupportResistanceEngine();

    @Test
    void preservesPivotConfirmationTimeAndNeverUsesAnUnconfirmedPivot() {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        List<PriceBar> bars = List.of(
                bar(start, 100, 99, 102, 98),
                bar(start.plus(1, ChronoUnit.HOURS), 99, 100, 101, 98),
                bar(start.plus(2, ChronoUnit.HOURS), 100, 97, 101, 96),
                bar(start.plus(3, ChronoUnit.HOURS), 97, 101, 102, 97),
                bar(start.plus(4, ChronoUnit.HOURS), 101, 103, 104, 100)
        );

        SupportResistanceResult beforeConfirmation = engine.analyze(
                bars.subList(0, 4), indicatorEngine.calculate(bars.subList(0, 4)), t -> t.plus(1, ChronoUnit.HOURS));
        SupportResistanceResult confirmed = engine.analyze(bars, indicatorEngine.calculate(bars), t -> t.plus(1, ChronoUnit.HOURS));

        assertThat(beforeConfirmation.supports()).isEmpty();
        assertThat(confirmed.supports()).hasSize(1);
        assertThat(confirmed.supports().getFirst().firstPivotTime()).isEqualTo(start.plus(2, ChronoUnit.HOURS));
        assertThat(confirmed.supports().getFirst().confirmedAt()).isEqualTo(start.plus(5, ChronoUnit.HOURS));
    }

    @Test
    void producesDeterministicExplainableScores() {
        List<PriceBar> bars = oscillatingBars(80);

        SupportResistanceResult first = engine.analyze(bars, indicatorEngine.calculate(bars), t -> t.plus(1, ChronoUnit.HOURS));
        SupportResistanceResult second = engine.analyze(bars, indicatorEngine.calculate(bars), t -> t.plus(1, ChronoUnit.HOURS));

        assertThat(first).isEqualTo(second);
        assertThat(first.supports()).isNotEmpty();
        assertThat(first.resistances()).isNotEmpty();
        first.supports().forEach(zone -> {
            assertThat(zone.score()).isBetween(0, 100);
            assertThat(zone.breakdown().total()).isEqualTo(zone.score());
            assertThat(zone.evidence()).isNotEmpty();
        });
    }

    private List<PriceBar> oscillatingBars(int count) {
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> {
                    double close = 100 + Math.sin(index * Math.PI / 4) * 8 + index * 0.03;
                    return bar(start.plus(index, ChronoUnit.HOURS), close - 1, close, close + 2, close - 2);
                })
                .toList();
    }

    private PriceBar bar(Instant time, double open, double close, double high, double low) {
        return new PriceBar(
                time,
                BigDecimal.valueOf(open),
                BigDecimal.valueOf(high),
                BigDecimal.valueOf(low),
                BigDecimal.valueOf(close),
                BigDecimal.valueOf(10)
        );
    }
}
