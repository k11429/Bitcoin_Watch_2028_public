package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static com.bitcoinwatch.market.candle.UpbitCandleCloseVerifierTests.*;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.ObjectMapper;

class UpbitCandleRestClientTests {
    final HttpClient http = mock(HttpClient.class);
    final MutableClock clock = new MutableClock(NOW);
    final CandlePayloadMapper mapper = new CandlePayloadMapper(new ObjectMapper(), clock);
    final UpbitCandleRestClient client = new UpbitCandleRestClient(http, mapper,
            properties(List.of(CandleTimeframe.MINUTE_1)), market(), clock, mock(CandleRecoveryStore.class));

    @Test void sendsBoundedExclusiveCursorAndPreservesSourceEventTime() throws Exception {
        respond(200, row(), Map.of());
        var result = client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, NOW.minusSeconds(10));
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().uri().getQuery()).isEqualTo("market=KRW-BTC&count=1&to=2026-09-09T08:05:00Z");
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().closed()).isTrue();
        assertThat(result.getFirst().eventTime()).isEqualTo(Instant.parse("2026-09-09T08:04:50Z"));
        assertThat(result.getFirst().receivedAt()).isEqualTo(NOW);
    }

    @Test void responseCrossingBoundaryCannotCertifyPreBoundaryRequest() throws Exception {
        clock.now = Instant.parse("2026-09-09T08:04:59Z");
        var response = response(200, row(), Map.of());
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenAnswer(call -> {
            clock.now = Instant.parse("2026-09-09T08:05:04Z"); return response;
        });
        var result = client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null);
        assertThat(result.getFirst().closed()).isFalse();
        assertThat(result.getFirst().receivedAt()).isEqualTo(clock.now);
    }

    @Test void rejectsCountsOutsideUpbitLimitWithoutSending() {
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 201, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 0, null)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(http);
    }

    @Test void sharedCooldownHonorsRetryAfterAndSendsNoRequestsUntilThen() throws Exception {
        respond(429, "not logged", Map.of("Retry-After", List.of("120")));
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null))
                .isInstanceOf(UpbitCandleRestClient.RateLimitedException.class);
        clock.now = NOW.plusSeconds(119);
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_5, 200, null))
                .isInstanceOf(UpbitCandleRestClient.RateLimitedException.class);
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        clock.now = NOW.plusSeconds(120);
        respond(200, "[]", Map.of());
        assertThat(client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null)).isEmpty();
        verify(http, times(2)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test void blocked418ResponseUsesConservativeCooldownWithoutExposingBody() throws Exception {
        respond(418, "upstream details", Map.of());
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null))
                .isInstanceOf(UpbitCandleRestClient.RateLimitedException.class).hasMessageNotContaining("upstream details");
        clock.now = NOW.plusSeconds(599);
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null))
                .isInstanceOf(UpbitCandleRestClient.RateLimitedException.class);
        verify(http, times(1)).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
    }

    @Test void nonSuccessResponseDoesNotBecomeAnEmptySuccessfulPage() throws Exception {
        respond(500, "[]", Map.of());
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null)).isInstanceOf(IOException.class);
    }

    @Test void oversizedPageIsRejected() throws Exception {
        respond(200, "[" + row().substring(1, row().length() - 1) + "," + row().substring(1, row().length() - 1) + "]", Map.of());
        assertThatThrownBy(() -> client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 1, null)).isInstanceOf(IOException.class);
    }

    void respond(int status, String body, Map<String, List<String>> headers) throws Exception {
        var result = response(status, body, headers);
        when(http.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(result);
    }
    HttpResponse<String> response(int status, String body, Map<String, List<String>> headers) {
        HttpResponse<String> result = mock(HttpResponse.class);
        when(result.statusCode()).thenReturn(status); when(result.body()).thenReturn(body);
        when(result.headers()).thenReturn(HttpHeaders.of(headers, (key, value) -> true));
        return result;
    }
    static String row() {
        return """
                [{"market":"KRW-BTC","candle_date_time_utc":"2026-09-09T08:04:00",
                  "opening_price":100,"high_price":110,"low_price":90,"trade_price":105,
                  "timestamp":%d,"candle_acc_trade_price":1000,"candle_acc_trade_volume":10}]
                """.formatted(Instant.parse("2026-09-09T08:04:50Z").toEpochMilli()).trim();
    }
}
