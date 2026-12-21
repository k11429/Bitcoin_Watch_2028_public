package com.bitcoinwatch.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class TechnicalIndicatorEngineTests {

    private final TechnicalIndicatorEngine engine = new TechnicalIndicatorEngine();

    @Test
    void calculatesGoldenIndicatorsFromDeterministicLinearFixture() {
        List<PriceBar> bars = new ArrayList<>();
        Instant start = Instant.parse("2026-01-01T00:00:00Z");
        for (int value = 1; value <= 250; value++) {
            BigDecimal close = BigDecimal.valueOf(value);
            bars.add(new PriceBar(
                    start.plus(value - 1L, ChronoUnit.MINUTES),
                    close,
                    close.add(BigDecimal.ONE),
                    close.subtract(BigDecimal.ONE),
                    close,
                    close.multiply(BigDecimal.TEN)
            ));
        }

        TechnicalIndicators indicators = engine.calculate(bars);

        assertThat(indicators.ma20()).isEqualByComparingTo("240.5");
        assertThat(indicators.ma60()).isEqualByComparingTo("220.5");
        assertThat(indicators.ma120()).isEqualByComparingTo("190.5");
        assertThat(indicators.ma200()).isEqualByComparingTo("150.5");
        assertThat(indicators.ema20()).isEqualByComparingTo("240.5");
        assertThat(indicators.ema50()).isEqualByComparingTo("225.5");
        assertThat(indicators.rsi14()).isEqualByComparingTo("100");
        assertThat(indicators.macd()).isEqualByComparingTo("7");
        assertThat(indicators.macdSignal()).isEqualByComparingTo("7");
        assertThat(indicators.macdHistogram()).isEqualByComparingTo("0");
        assertThat(indicators.atr14()).isEqualByComparingTo("2");
        assertThat(indicators.bollingerMiddle()).isEqualByComparingTo("240.5");
        assertThat(indicators.bollingerUpper()).isEqualByComparingTo("252.032562594671");
        assertThat(indicators.bollingerLower()).isEqualByComparingTo("228.967437405329");
        assertThat(indicators.volume()).isEqualByComparingTo("2500");
        assertThat(indicators.volumeMa20()).isEqualByComparingTo("2405");
    }

    @Test
    void returnsUnavailableValuesInsteadOfInventingIndicatorsForShortHistory() {
        TechnicalIndicators indicators = engine.calculate(List.of(new PriceBar(
                Instant.EPOCH, BigDecimal.ONE, BigDecimal.TWO, BigDecimal.ZERO,
                BigDecimal.ONE, BigDecimal.TEN)));

        assertThat(indicators.ma20()).isNull();
        assertThat(indicators.rsi14()).isNull();
        assertThat(indicators.macd()).isNull();
        assertThat(indicators.volume()).isEqualByComparingTo("10");
    }
}
