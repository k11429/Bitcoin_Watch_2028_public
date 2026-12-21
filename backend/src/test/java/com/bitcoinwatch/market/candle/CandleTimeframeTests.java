package com.bitcoinwatch.market.candle;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CandleTimeframeTests {

    @Test
    void distinguishesMinuteAndMonthCodes() {
        assertThat(CandleTimeframe.fromCode("1m")).isEqualTo(CandleTimeframe.MINUTE_1);
        assertThat(CandleTimeframe.fromCode("1M")).isEqualTo(CandleTimeframe.MONTH_1);
    }

    @Test
    void advancesMonthlyCandlesByCalendarMonth() {
        assertThat(CandleTimeframe.MONTH_1.nextOpenTime(Instant.parse("2024-02-01T00:00:00Z")))
                .isEqualTo(Instant.parse("2024-03-01T00:00:00Z"));
        assertThat(CandleTimeframe.MONTH_1.nextOpenTime(Instant.parse("2026-02-01T00:00:00Z")))
                .isEqualTo(Instant.parse("2026-03-01T00:00:00Z"));
    }
}
