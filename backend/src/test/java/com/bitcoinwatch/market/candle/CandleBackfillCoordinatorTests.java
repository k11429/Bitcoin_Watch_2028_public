package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.stream.IntStream;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CandleBackfillCoordinatorTests {
    private final HttpClient http = mock(HttpClient.class);
    private final CandlePayloadMapper mapper = mock(CandlePayloadMapper.class);

    @Test
    void paginatesWithExclusiveOldestCursorToReachConfiguredHistory() throws Exception {
        response();
        when(mapper.parseUpbitRest(anyString(), eq("KRW-BTC"), eq(CandleTimeframe.DAY_1), any(Instant.class)))
                .thenReturn(page(0, 200), page(200, 50));
        var candles = coordinator(250).fetchUpbitCandles("KRW-BTC", CandleTimeframe.DAY_1);
        assertThat(candles).hasSize(250);
        assertThat(candles.stream().map(CandleData::openTime)).doesNotHaveDuplicates().isSorted();
        var requests = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http, times(2)).send(requests.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(requests.getAllValues().getFirst().uri().getQuery()).contains("count=200").doesNotContain("to=");
        assertThat(requests.getAllValues().getLast().uri().getQuery()).contains("count=50")
                .contains("to=" + page(0, 200).getLast().openTime());
    }

    @Test
    void minimumConfigurationStillReservesOneOpenCandle() throws Exception {
        response();
        when(mapper.parseUpbitRest(anyString(), eq("KRW-BTC"), eq(CandleTimeframe.DAY_1), any(Instant.class)))
                .thenReturn(page(0, 200), page(200, 1));
        assertThat(coordinator(200).fetchUpbitCandles("KRW-BTC", CandleTimeframe.DAY_1)).hasSize(201);
    }

    @Test
    void shortHistoryStopsWithoutFabricatingMissingCandles() throws Exception {
        response();
        when(mapper.parseUpbitRest(anyString(), eq("KRW-BTC"), eq(CandleTimeframe.DAY_1), any(Instant.class))).thenReturn(page(0, 109));
        assertThat(coordinator(250).fetchUpbitCandles("KRW-BTC", CandleTimeframe.DAY_1)).hasSize(109);
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    void repeatedPageCannotCauseInfinitePagination() throws Exception {
        response();
        when(mapper.parseUpbitRest(anyString(), eq("KRW-BTC"), eq(CandleTimeframe.DAY_1), any(Instant.class))).thenReturn(page(0, 200));
        assertThat(coordinator(250).fetchUpbitCandles("KRW-BTC", CandleTimeframe.DAY_1)).hasSize(200);
        verify(http, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test
    void olderPageFailurePreservesAlreadyFetchedRecentCandles() throws Exception {
        response();
        when(mapper.parseUpbitRest(anyString(), eq("KRW-BTC"), eq(CandleTimeframe.DAY_1), any(Instant.class)))
                .thenReturn(page(0, 200)).thenThrow(new IOException("older page unavailable"));
        assertThat(coordinator(250).fetchUpbitCandles("KRW-BTC", CandleTimeframe.DAY_1)).hasSize(200);
    }

    private void response() throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(200);
        when(response.body()).thenReturn("[]");
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);
    }

    private CandleBackfillCoordinator coordinator(int limit) {
        var settings = new MarketDataProperties.ProviderSettings("KRW-BTC", URI.create("https://example.test"), URI.create("wss://example.test"));
        var market = new MarketDataProperties(true, Duration.ofSeconds(15), Duration.ofSeconds(30), Duration.ofSeconds(10),
                Duration.ofSeconds(1), Duration.ofSeconds(30), settings, settings);
        var properties = new CandleDataProperties(true, limit, Duration.ofMinutes(15), List.of(CandleTimeframe.DAY_1),
                URI.create("https://example.test/binance"), URI.create("https://example.test/candles"));
        return new CandleBackfillCoordinator(mock(ScheduledExecutorService.class), market, properties,
                mock(BinanceCandleRestClient.class), mock(CandleIngestionService.class), new UpbitCandleRestClient(http, mapper, properties, market, Clock.systemUTC(), mock(CandleRecoveryStore.class)));
    }

    private List<CandleData> page(int offset, int count) {
        return IntStream.range(offset, offset + count).mapToObj(i -> {
            Instant start = Instant.parse("2026-09-08T00:00:00Z").minus(Duration.ofDays(i));
            return new CandleData(MarketDataProviderId.UPBIT, "KRW-BTC", CandleTimeframe.DAY_1, start, start.plus(Duration.ofDays(1)),
                    BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN,
                    true, CandleSource.REST, start, start);
        }).toList();
    }
}
