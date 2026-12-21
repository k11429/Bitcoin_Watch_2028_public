package com.bitcoinwatch.analysis.structure;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.bitcoinwatch.analysis.PriceBar;
import org.junit.jupiter.api.Test;

class MarketRegimeEngineTests {

    private final MarketRegimeEngine engine = new MarketRegimeEngine();

    @Test
    void classifiesAlignedUptrendAsStrongBull() {
        MarketRegimeResult result = engine.analyze(fixture(true));

        assertThat(result.regime()).isEqualTo(MarketRegime.STRONG_BULL);
        assertThat(result.score()).isGreaterThanOrEqualTo(80);
        assertThat(result.timeframes()).hasSize(3);
    }

    @Test
    void classifiesAlignedDowntrendAsBearWithoutFutureData() {
        Map<String, List<PriceBar>> bars = fixture(false);

        MarketRegimeResult result = engine.analyze(bars);
        MarketRegimeResult repeated = engine.analyze(bars);

        assertThat(result).isEqualTo(repeated);
        assertThat(result.regime()).isEqualTo(MarketRegime.BEAR);
        assertThat(result.score()).isLessThan(20);
    }

    private Map<String, List<PriceBar>> fixture(boolean rising) {
        Map<String, List<PriceBar>> result = new LinkedHashMap<>();
        result.put("4h", bars(rising, 4));
        result.put("1d", bars(rising, 24));
        result.put("1w", bars(rising, 168));
        return result;
    }

    private List<PriceBar> bars(boolean rising, int hoursPerBar) {
        Instant start = Instant.parse("2020-01-01T00:00:00Z");
        return IntStream.range(0, 250)
                .mapToObj(index -> {
                    double close = rising ? 100 + index : 400 - index;
                    BigDecimal price = BigDecimal.valueOf(close);
                    return new PriceBar(
                            start.plus((long) index * hoursPerBar, ChronoUnit.HOURS),
                            price,
                            price.add(BigDecimal.ONE),
                            price.subtract(BigDecimal.ONE),
                            price,
                            BigDecimal.TEN
                    );
                })
                .toList();
    }
}
