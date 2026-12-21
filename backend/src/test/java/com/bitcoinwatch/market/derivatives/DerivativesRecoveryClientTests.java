package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

class DerivativesRecoveryClientTests {
    private final Instant from = Instant.parse("2026-09-01T00:00:00Z");
    private final Instant to = from.plusSeconds(28800);
    private DerivativesClient client() {
        var properties = new DerivativesProperties(true, true, true, Duration.ofSeconds(60), Duration.ofMinutes(3), Duration.ofSeconds(8),
                URI.create("https://fapi.binance.com"), URI.create("https://api.bybit.com"));
        return spy(new DerivativesClient(mock(HttpClient.class), properties, new DerivativesPayloadMapper(new ObjectMapper()),
                Clock.fixed(to.plusSeconds(3600), ZoneOffset.UTC)));
    }
    @Test void bybitUsesBoundedTimeWindowsAndKlineSpecificParameterNames() throws Exception {
        var client = client();
        doAnswer(invocation -> {
            String path = invocation.getArgument(1);
            String row = path.contains("funding/history") ? "{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"0.0001\",\"fundingRateTimestamp\":\"" + from.toEpochMilli() + "\"}"
                    : path.contains("open-interest") ? "{\"singleOpenInterest\":\"100\",\"timestamp\":\"" + from.toEpochMilli() + "\"}"
                    : "[\"" + from.toEpochMilli() + "\",\"100000\"]";
            return "{\"retCode\":0,\"result\":{\"category\":\"linear\",\"symbol\":\"BTCUSDT\",\"list\":[" + row + "]}}";
        }).when(client).get(any(), any());
        var snapshot = client.fetchHistory("BYBIT", from, to);
        assertThat(snapshot.openInterestBtc().getFirst().value()).isEqualByComparingTo("100");
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(3)).get(eq(URI.create("https://api.bybit.com")), paths.capture());
        assertThat(paths.getAllValues()).allMatch(p -> p.contains("limit=200"));
        assertThat(paths.getAllValues().getFirst()).contains("startTime=" + from.toEpochMilli(), "endTime=" + (to.toEpochMilli() - 1));
        assertThat(paths.getAllValues().getLast()).contains("&start=" + from.toEpochMilli(), "&end=" + (to.toEpochMilli() - 1)).doesNotContain("startTime");
    }
    @Test void binanceUsesExclusiveEndTranslatedToInclusiveMilliseconds() throws Exception {
        var client = client(); doReturn("[]").when(client).get(any(), any());
        var result = client.fetchHistory("BINANCE_FUTURES", from, to);
        assertThat(result.openInterestBtc()).isEmpty();
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(3)).get(any(), paths.capture());
        assertThat(paths.getAllValues()).allMatch(p -> p.contains("endTime=" + (to.toEpochMilli() - 1)));
    }
    @Test void invalidAndFutureRangesNeverReachProvider() throws Exception {
        var client = client();
        assertThatThrownBy(() -> client.fetchHistory("BYBIT", from, to.plusSeconds(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetchHistory("OTHER", from, to)).isInstanceOf(IllegalArgumentException.class);
        verify(client, never()).get(any(), any());
    }
    @Test void liveFundingRequestsThirtySettlementsAndOneCurrentMetadataEndpoint() throws Exception {
        var client = client(); doReturn("[]").when(client).get(any(), any());
        client.fetch("BINANCE_FUTURES");
        var paths = ArgumentCaptor.forClass(String.class);
        verify(client, times(4)).get(any(), paths.capture());
        assertThat(paths.getAllValues().getFirst()).contains("fundingRate?symbol=BTCUSDT&limit=30");
        assertThat(paths.getAllValues().getLast()).isEqualTo("/fapi/v1/fundingInfo");
    }
    @Test void missingOrFailedMetadataDoesNotDeleteRawFundingAndPriceOi() throws Exception {
        var client = client(); doReturn("[]").when(client).get(any(), any());
        doThrow(new java.io.IOException("HTTP 503")).when(client).get(any(),eq("/fapi/v1/fundingInfo"));
        var snapshot = client.fetch("BINANCE_FUTURES");
        assertThat(snapshot.fundingMetadataStatus()).isEqualTo("UNAVAILABLE");
        assertThat(snapshot.fundingSchedules()).isEmpty();
    }
}
