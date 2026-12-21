package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class CandlePayloadMapperTests {

    private static final Instant NOW = Instant.parse("2026-09-08T00:05:30Z");
    private final CandlePayloadMapper mapper = new CandlePayloadMapper(
            new ObjectMapper(), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void mapsBinanceRestAndWebSocketCandles() throws Exception {
        List<CandleData> rest = mapper.parseBinanceRest("""
                [[1788825600000,"56000.0","56100.0","55900.0","56050.0","12.5",
                  1788825659999,"700000.0",42,"0","0","0"]]
                """, "BTCUSDT", CandleTimeframe.MINUTE_1);
        CandleData websocket = mapper.parseBinanceWebSocket("""
                {"e":"kline","E":1788825660500,"s":"BTCUSDT","k":{
                 "t":1788825660000,"T":1788825719999,"s":"BTCUSDT","i":"1m",
                 "o":"56050.0","c":"56080.0","h":"56120.0","l":"56020.0",
                 "v":"3.25","x":false,"q":"182100.0"}}
                """, "BTCUSDT");

        assertThat(rest).hasSize(1);
        assertThat(rest.getFirst().closePrice()).isEqualByComparingTo("56050.0");
        assertThat(rest.getFirst().quoteVolume()).isEqualByComparingTo("700000.0");
        assertThat(rest.getFirst().eventTime()).isEqualTo(NOW);
        assertThat(websocket.timeframe()).isEqualTo(CandleTimeframe.MINUTE_1);
        assertThat(websocket.closed()).isFalse();
        assertThat(websocket.source()).isEqualTo(CandleSource.WEBSOCKET);
    }

    @Test
    void mapsUpbitRestAndWebSocketCandles() throws Exception {
        List<CandleData> rest = mapper.parseUpbitRest("""
                [{"market":"KRW-BTC","candle_date_time_utc":"2026-09-08T00:00:00",
                  "opening_price":78000000,"high_price":78100000,"low_price":77900000,
                  "trade_price":78050000,"timestamp":1788825659000,
                  "candle_acc_trade_price":500000000,"candle_acc_trade_volume":6.4}]
                """, "KRW-BTC", CandleTimeframe.MINUTE_1);
        CandleData websocket = mapper.parseUpbitWebSocket("""
                {"type":"candle.5m","code":"KRW-BTC",
                 "candle_date_time_utc":"2026-09-08T00:05:00",
                 "opening_price":78050000,"high_price":78200000,"low_price":78000000,
                 "trade_price":78150000,"timestamp":1788825960000,
                 "candle_acc_trade_price":900000000,"candle_acc_trade_volume":11.5}
                """, "KRW-BTC");

        assertThat(rest.getFirst().openTime()).isEqualTo(Instant.parse("2026-09-08T00:00:00Z"));
        assertThat(rest.getFirst().closed()).isTrue();
        assertThat(websocket.timeframe()).isEqualTo(CandleTimeframe.MINUTE_5);
        assertThat(websocket.closePrice()).isEqualByComparingTo("78150000");
    }

    @Test
    void mapsWeeklyAndMonthlyRestCandlesWithCalendarCloseTimes() throws Exception {
        String payload = """
                [{"market":"KRW-BTC","candle_date_time_utc":"2026-02-01T00:00:00",
                  "opening_price":110000000,"high_price":120000000,"low_price":108000000,
                  "trade_price":117000000,"timestamp":1772323199000,
                  "candle_acc_trade_price":900000000000,"candle_acc_trade_volume":8000}]
                """;

        CandleData monthly = mapper.parseUpbitRest(
                payload, "KRW-BTC", CandleTimeframe.MONTH_1).getFirst();

        assertThat(monthly.openTime()).isEqualTo(Instant.parse("2026-02-01T00:00:00Z"));
        assertThat(monthly.closeTime()).isEqualTo(Instant.parse("2026-03-01T00:00:00Z"));
        assertThat(monthly.timeframe()).isEqualTo(CandleTimeframe.MONTH_1);
        assertThat(CandleTimeframe.WEEK_1.nextOpenTime(Instant.parse("2026-02-02T00:00:00Z")))
                .isEqualTo(Instant.parse("2026-02-09T00:00:00Z"));
    }

    @Test
    void delayedUpbitStreamMessageIsNotRestConfirmationEvenAfterClose() throws Exception {
        String payload = """
                {"type":"candle.1m","code":"KRW-BTC","candle_date_time_utc":"2026-09-08T00:00:00",
                 "opening_price":100,"high_price":110,"low_price":90,"trade_price":105,
                 "timestamp":1788825659000,"candle_acc_trade_price":1000,"candle_acc_trade_volume":10}
                """;
        var result = mapper.parseUpbitWebSocket(payload, "KRW-BTC");
        assertThat(result.closeTime()).isBefore(NOW);
        assertThat(result.closed()).isFalse();
        assertThat(result.source()).isEqualTo(CandleSource.WEBSOCKET);
    }
}
