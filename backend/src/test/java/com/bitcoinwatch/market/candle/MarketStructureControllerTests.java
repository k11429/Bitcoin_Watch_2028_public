package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEventEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.junit.jupiter.api.Test;

class MarketStructureControllerTests {
    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");

    @Test
    void trendDoesNotDependOnSelectedChartTimeframeOrLimit() {
        CandleQueryService query = mock(CandleQueryService.class);
        when(query.latest(any(), anyString(), any(), anyInt())).thenAnswer(invocation -> {
            CandleTimeframe tf = invocation.getArgument(2);
            int limit = invocation.getArgument(3);
            var candles = new ArrayList<MarketCandle>();
            Instant end = NOW.minusSeconds(60);
            for (int i = 0; i < 251; i++) {
                Instant start = tf.previousOpenTime(end);
                double price = 1000 - i;
                candles.addFirst(candle(tf, start, end, price, price + 2, price - 2, true));
                end = start;
            }
            return List.copyOf(candles.subList(Math.max(0, candles.size() - limit), candles.size()));
        });
        var controller = controller(query);
        var minute = controller.structure("BINANCE_SPOT", "btcusdt", "1m", 1);
        var daily = controller.structure("BINANCE_SPOT", "BTCUSDT", "1d", 10);
        assertThat(minute.trendState()).isEqualTo(daily.trendState());
        assertThat(minute.trendState().score()).isNotNull();
        assertThat(minute.trendState().timeframes()).allMatch(e -> e.candleCount() == 250);
        assertThat(minute.regime().score()).isEqualTo(minute.trendState().score());
        assertThat(minute.regime().timeframes().getFirst().close()).isNotNull();
    }

    @Test
    void zoneRequiresTheSecondRightHandCandleToBeClosed() {
        CandleQueryService query = mock(CandleQueryService.class);
        Instant start = NOW.minus(Duration.ofHours(5));
        var bars = new ArrayList<>(List.of(
                candle(CandleTimeframe.HOUR_1, start, start.plusSeconds(3600), 100, 102, 99, true),
                candle(CandleTimeframe.HOUR_1, start.plusSeconds(3600), start.plusSeconds(7200), 100, 101, 98, true),
                candle(CandleTimeframe.HOUR_1, start.plusSeconds(7200), start.plusSeconds(10800), 97, 101, 96, true),
                candle(CandleTimeframe.HOUR_1, start.plusSeconds(10800), start.plusSeconds(14400), 101, 102, 97, true),
                candle(CandleTimeframe.HOUR_1, start.plusSeconds(14400), NOW, 103, 104, 100, false)));
        when(query.latest(any(), anyString(), any(), anyInt())).thenAnswer(i ->
                i.getArgument(2) == CandleTimeframe.HOUR_1 ? List.copyOf(bars) : List.of());
        var controller = controller(query);
        assertThat(controller.structure("BINANCE_SPOT", "BTCUSDT", "1h", 250).zones().supports()).isEmpty();
        bars.set(4, candle(CandleTimeframe.HOUR_1, start.plusSeconds(14400), NOW, 103, 104, 100, true));
        var confirmed = controller.structure("BINANCE_SPOT", "BTCUSDT", "1h", 250).zones();
        assertThat(confirmed.supports()).hasSize(1);
        assertThat(confirmed.supports().getFirst().confirmedAt()).isEqualTo(NOW);
        assertThat(confirmed.asOf()).isEqualTo(NOW);
    }

    private MarketStructureController controller(CandleQueryService query) {
        var store = mock(MarketStructureEventStore.class);
        when(store.evaluate(anyString(), anyString(), any(), any(), any())).thenAnswer(i ->
                new SupportResistanceEventEngine(new SupportResistanceEngine(), new TechnicalIndicatorEngine()).analyze(
                        i.getArgument(0), i.getArgument(1), ((CandleTimeframe) i.getArgument(2)).code(), i.getArgument(3),
                        List.of(), ((CandleTimeframe) i.getArgument(2))::nextOpenTime, i.getArgument(4)));
        return new MarketStructureController(query, new TechnicalIndicatorEngine(), new SupportResistanceEngine(),
                new TrendStateEngine(), new MarketStructureEventService(store), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private MarketCandle candle(CandleTimeframe tf, Instant start, Instant end, double price, double high, double low, boolean closed) {
        return MarketCandle.create(new CandleData(MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", tf, start, end,
                BigDecimal.valueOf(price), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(price),
                BigDecimal.TEN, BigDecimal.valueOf(1000), closed, CandleSource.REST, end, end), end);
    }
}
