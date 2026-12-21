package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class WatchlistDailyClientTests {
    final BinanceCandleRestClient binance = mock(BinanceCandleRestClient.class);
    final UpbitCandleRestClient upbit = mock(UpbitCandleRestClient.class);
    final WatchlistDailyClient client = new WatchlistDailyClient(binance, upbit);
    final Instant at = Instant.parse("2026-09-09T12:10:00Z"), end = Instant.parse("2026-09-09T12:00:00Z");
    CandleData bar(String symbol, Instant open, boolean closed) {
        return new CandleData(MarketDataProviderId.UPBIT, symbol, CandleTimeframe.HOUR_4, open, open.plusSeconds(14400),
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN, closed, CandleSource.REST, at, at);
    }
    @Test void requestsClosedWindowAndExcludesOlderGapSubstitutesOpenBarsAndWrongSymbols() throws Exception {
        var valid = bar("KRW-LINK", end.minusSeconds(14400), true);
        when(upbit.fetch("KRW-LINK", CandleTimeframe.HOUR_4, 200, end)).thenReturn(List.of(valid,
                bar("KRW-LINK", end, false), bar("KRW-LINK", end.minusSeconds(201L * 14400), true), bar("KRW-ETH", end.minusSeconds(14400), true)));
        assertThat(client.signalBars(MarketDataProviderId.UPBIT, "KRW-LINK", at)).containsExactly(valid);
        verifyNoInteractions(binance);
    }
    @Test void binanceUsesExactLatest200IntervalRangeAfterAnyDowntime() throws Exception {
        when(binance.fetch("LINKUSDT", CandleTimeframe.HOUR_4, 200, end.minusSeconds(200L * 14400), end)).thenReturn(List.of());
        assertThat(client.signalBars(MarketDataProviderId.BINANCE_SPOT, "LINKUSDT", at)).isEmpty();
        verify(binance).fetch("LINKUSDT", CandleTimeframe.HOUR_4, 200, end.minusSeconds(200L * 14400), end);
    }
    @Test void upbitRuleWindowPagesTwoTimesWithoutInventingMissingBars() throws Exception {
        var first = java.util.stream.IntStream.rangeClosed(1, 200).mapToObj(i -> bar("KRW-LINK", end.minusSeconds(i * 14400L), true)).toList();
        var second = java.util.stream.IntStream.rangeClosed(201, 250).mapToObj(i -> bar("KRW-LINK", end.minusSeconds(i * 14400L), true)).toList();
        when(upbit.fetch("KRW-LINK", CandleTimeframe.HOUR_4, 200, end)).thenReturn(first);
        when(upbit.fetch("KRW-LINK", CandleTimeframe.HOUR_4, 50, end.minusSeconds(200L * 14400))).thenReturn(second);
        var actual = client.ruleBars(MarketDataProviderId.UPBIT, "KRW-LINK", CandleTimeframe.HOUR_4, at);
        assertThat(actual).hasSize(250);
        assertThat(actual.getFirst().openTime()).isEqualTo(end.minusSeconds(250L * 14400));
        assertThat(actual.getLast().closeTime()).isEqualTo(end);
        verify(upbit, times(2)).fetch(eq("KRW-LINK"), eq(CandleTimeframe.HOUR_4), anyInt(), any());
    }
    @Test void newListingAndNoTradeIntervalsStayShortAndDoNotPageForever() throws Exception {
        when(upbit.fetch("KRW-LINK", CandleTimeframe.HOUR_4, 200, end)).thenReturn(List.of(
                bar("KRW-LINK", end.minusSeconds(14400), true), bar("KRW-LINK", end.minusSeconds(3L * 14400), true),
                bar("KRW-LINK", end, false), bar("KRW-ETH", end.minusSeconds(14400), true),
                bar("KRW-LINK", end.minusSeconds(251L * 14400), true)));
        assertThat(client.ruleBars(MarketDataProviderId.UPBIT, "KRW-LINK", CandleTimeframe.HOUR_4, at)).hasSize(2);
        verify(upbit, times(1)).fetch(anyString(), any(), anyInt(), any());
    }
    @Test void dailyAndWeeklyRuleRangesUseTheirOwnClosedBoundaries() throws Exception {
        for (var tf : List.of(CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1)) {
            Instant through = tf.floorOpenTime(at), start = through;
            for (int i = 0; i < 250; i++) start = tf.previousOpenTime(start);
            when(binance.fetch("ETHUSDT", tf, 250, start, through)).thenReturn(List.of());
            assertThat(client.ruleBars(MarketDataProviderId.BINANCE_SPOT, "ETHUSDT", tf, at)).isEmpty();
            verify(binance).fetch("ETHUSDT", tf, 250, start, through);
        }
        assertThatThrownBy(() -> client.ruleBars(MarketDataProviderId.UPBIT, "KRW-ETH", CandleTimeframe.MINUTE_1, at)).isInstanceOf(IllegalArgumentException.class);
    }
}
