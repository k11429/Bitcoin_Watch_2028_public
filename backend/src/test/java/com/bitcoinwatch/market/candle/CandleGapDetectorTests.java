package com.bitcoinwatch.market.candle;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CandleGapDetectorTests {

    private final CandleGapDetector detector = new CandleGapDetector();

    @Test
    void detectsMissingCalendarMonthsWithoutAssumingThirtyDays() {
        MarketCandle january = candleAt("2026-01-01T00:00:00Z");
        MarketCandle april = candleAt("2026-04-01T00:00:00Z");

        assertThat(detector.detect(List.of(january, april), CandleTimeframe.MONTH_1))
                .containsExactly(new CandleGap(
                        Instant.parse("2026-02-01T00:00:00Z"),
                        Instant.parse("2026-03-01T00:00:00Z"),
                        2
                ));
    }

    private static MarketCandle candleAt(String openTime) {
        MarketCandle candle = mock(MarketCandle.class);
        when(candle.getOpenTime()).thenReturn(Instant.parse(openTime));
        return candle;
    }
}
