package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

class FundingHistoryClientTests {
    private static final Instant FROM = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant TO = FROM.plus(Duration.ofDays(7));
    private static final Instant NOW = FROM.plus(Duration.ofDays(8));

    private DerivativesClient client() {
        var properties = new DerivativesProperties(true, true, true, Duration.ofMinutes(1),
                Duration.ofMinutes(3), Duration.ofSeconds(8), URI.create("https://fapi.binance.com"),
                URI.create("https://api.bybit.com"));
        return spy(new DerivativesClient(mock(HttpClient.class), properties,
                new DerivativesPayloadMapper(new ObjectMapper()), Clock.fixed(NOW, ZoneOffset.UTC)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"BINANCE_FUTURES", "BYBIT"})
    void fundingOnlyRequestReturnsSortedUniquePointsWithinExclusiveRange(String provider) throws Exception {
        var client = client();
        doReturn(response(provider, List.of(row(provider, TO, "0.001"), row(provider, FROM.plusSeconds(10), "0.0002"),
                row(provider, FROM.minusMillis(1), "0.001"), row(provider, FROM, "0.0001"),
                row(provider, FROM, "0.00010"), row(provider, NOW.plusSeconds(1), "0.001"))))
                .when(client).get(any(), any());

        var result = client.fetchFundingHistory(provider, FROM, TO);

        assertThat(result).extracting(DerivativesSnapshot.Point::at).containsExactly(FROM, FROM.plusSeconds(10));
        assertThat(result.getFirst().value()).isEqualByComparingTo("0.0001");
        var path = ArgumentCaptor.forClass(String.class);
        verify(client).get(eq(URI.create(provider.equals("BYBIT") ? "https://api.bybit.com" : "https://fapi.binance.com")), path.capture());
        assertThat(path.getValue()).contains("limit=200", "startTime=" + FROM.toEpochMilli(), "endTime=" + (TO.toEpochMilli() - 1))
                .doesNotContain("open-interest", "openInterest", "kline", "fundingInfo", "instruments-info");
        assertThat(path.getValue()).startsWith(provider.equals("BYBIT") ? "/v5/market/funding/history?category=linear&symbol=BTCUSDT"
                : "/fapi/v1/fundingRate?symbol=BTCUSDT");
    }

    @Test
    void binanceAdvancesAscendingUsingRawCountAndIrregularTimestampNotFilteredCount() throws Exception {
        var client = client();
        var firstPage = new ArrayList<String>();
        IntStream.range(0, 199).forEach(i -> firstPage.add(row("BINANCE_FUTURES", FROM, "0.0001")));
        firstPage.add(row("BINANCE_FUTURES", FROM.plusSeconds(100), "0.1").replace("}", ",\"rateType\":\"Irregular\"}"));
        doReturn(response("BINANCE_FUTURES", firstPage), response("BINANCE_FUTURES",
                List.of(row("BINANCE_FUTURES", FROM.plusSeconds(200), "0.0002"))))
                .when(client).get(any(), any());

        var result = client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO);

        assertThat(result).extracting(DerivativesSnapshot.Point::at).containsExactly(FROM, FROM.plusSeconds(200));
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(2)).get(any(), paths.capture());
        assertThat(paths.getAllValues().getLast()).contains("startTime=" + (FROM.plusSeconds(100).toEpochMilli() + 1),
                "endTime=" + (TO.toEpochMilli() - 1));
    }

    @Test
    void bybitAdvancesDescendingThroughFullPagesAndReturnsAscendingResult() throws Exception {
        var client = client();
        var page = IntStream.range(0, 200).mapToObj(i -> row("BYBIT", FROM.plusSeconds(500 - i), "0.0001")).toList();
        doReturn(response("BYBIT", page), response("BYBIT", List.of(row("BYBIT", FROM, "0.0002"))))
                .when(client).get(any(), any());

        var result = client.fetchFundingHistory("BYBIT", FROM, TO);

        assertThat(result).hasSize(201);
        assertThat(result.getFirst().at()).isEqualTo(FROM);
        assertThat(result.getLast().at()).isEqualTo(FROM.plusSeconds(500));
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(2)).get(any(), paths.capture());
        assertThat(paths.getAllValues().getLast()).contains("startTime=" + FROM.toEpochMilli(),
                "endTime=" + (FROM.plusSeconds(301).toEpochMilli() - 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"BINANCE_FUTURES", "BYBIT"})
    void conflictingDuplicatesFailWithoutReturningPartialHistory(String provider) throws Exception {
        var client = client();
        doReturn(response(provider, List.of(row(provider, FROM, "0.0001"), row(provider, FROM, "0.0002"))))
                .when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory(provider, FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("Invalid Funding history response");
    }

    @Test
    void detectsConflictsBetweenPages() throws Exception {
        var client = client();
        var page = IntStream.range(0, 200).mapToObj(i -> row("BINANCE_FUTURES", FROM.plusSeconds(i), "0.0001")).toList();
        doReturn(response("BINANCE_FUTURES", page), response("BINANCE_FUTURES", List.of(row("BINANCE_FUTURES", FROM, "0.0002"))))
                .when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("Conflicting Funding history");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BINANCE_FUTURES", "BYBIT"})
    void repeatedFullPageFailsInsteadOfLoopingOrTreatingDeduplicatedCountAsComplete(String provider) throws Exception {
        var client = client();
        var page = IntStream.range(0, 200).mapToObj(i -> row(provider, FROM.plusSeconds(200 + i), "0.0001")).toList();
        doReturn(response(provider, page)).when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory(provider, FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("progress");
        verify(client, times(2)).get(any(), any());
    }

    @Test
    void ignoredCursorOnShortSecondPageAlsoFails() throws Exception {
        var client = client();
        var page = IntStream.range(0, 200).mapToObj(i -> row("BINANCE_FUTURES", FROM.plusSeconds(i), "0.0001")).toList();
        doReturn(response("BINANCE_FUTURES", page), response("BINANCE_FUTURES", List.of(row("BINANCE_FUTURES", FROM, "0.0001"))))
                .when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("progress");
    }

    @Test
    void refusesOversizedResponseOrFullPageOutsideRequestedWindow() throws Exception {
        var client = client();
        var tooMany = IntStream.range(0, 201).mapToObj(i -> row("BINANCE_FUTURES", FROM.plusSeconds(i), "0.0001")).toList();
        doReturn(response("BINANCE_FUTURES", tooMany)).when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("limit");
        var outside = IntStream.range(0, 200).mapToObj(i -> row("BINANCE_FUTURES", TO.plusSeconds(i), "0.0001")).toList();
        doReturn(response("BINANCE_FUTURES", outside)).when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("cursor");
    }

    @Test
    void stopsAtPageCapAndExplicitlyReportsIncompleteData() throws Exception {
        var client = client();
        doAnswer(invocation -> {
            String path = invocation.getArgument(1);
            long start = Long.parseLong(path.substring(path.indexOf("&startTime=") + 11, path.indexOf("&endTime=")));
            return response("BINANCE_FUTURES", IntStream.range(0, 200)
                    .mapToObj(i -> row("BINANCE_FUTURES", Instant.ofEpochMilli(start + i), "0.0001")).toList());
        }).when(client).get(any(), any());
        assertThatThrownBy(() -> client.fetchFundingHistory("BINANCE_FUTURES", FROM, TO))
                .isInstanceOf(IOException.class).hasMessageContaining("maximum number of pages");
        verify(client, times(16)).get(any(), any());
    }

    @Test
    void invalidProviderFutureNullReversedOrOverlongRangesNeverReachProvider() throws Exception {
        var client = client();
        assertThatThrownBy(() -> client.fetchFundingHistory("OTHER", FROM, TO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory(null, FROM, TO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", null, TO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", FROM, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", FROM, NOW.plusMillis(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", FROM.minusMillis(1), NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", FROM, FROM)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", TO, FROM)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", Instant.MIN, Instant.MIN.plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class);
        verify(client, never()).get(any(), any());
    }

    @Test
    void acceptsEightDayBoundaryAndTranslatesFractionalMillisecondsWithoutIncludingOutsidePoints() throws Exception {
        var client = client();
        doReturn("[]").when(client).get(any(), any());
        assertThat(client.fetchFundingHistory("BINANCE_FUTURES", FROM, NOW)).isEmpty();
        client.fetchFundingHistory("BINANCE_FUTURES", FROM.plusNanos(1), FROM.plusMillis(2).plusNanos(1));
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(2)).get(any(), paths.capture());
        assertThat(paths.getAllValues().getLast()).contains("startTime=" + (FROM.toEpochMilli() + 1),
                "endTime=" + (FROM.toEpochMilli() + 2));
    }

    @Test
    void rejectsProviderErrorCategoryAndWrongSymbolUsingExistingMapperValidation() throws Exception {
        var client = client();
        for (String payload : List.of("{\"retCode\":10006}", response("BYBIT", List.of()).replace("linear", "inverse"),
                response("BYBIT", List.of(row("BYBIT", FROM, "0.001"))).replace("BTCUSDT", "ETHUSDT"))) {
            doReturn(payload).when(client).get(any(), any());
            assertThatThrownBy(() -> client.fetchFundingHistory("BYBIT", FROM, TO)).isInstanceOf(IOException.class);
        }
    }

    private static String row(String provider, Instant at, String rate) {
        return "{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"" + rate + "\",\""
                + (provider.equals("BYBIT") ? "fundingRateTimestamp" : "fundingTime") + "\":\"" + at.toEpochMilli() + "\"}";
    }

    private static String response(String provider, List<String> rows) {
        String data = "[" + String.join(",", rows) + "]";
        return provider.equals("BYBIT")
                ? "{\"retCode\":0,\"result\":{\"category\":\"linear\",\"list\":" + data + "}}" : data;
    }
}
