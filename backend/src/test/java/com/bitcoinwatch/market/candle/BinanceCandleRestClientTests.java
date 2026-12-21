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

class BinanceCandleRestClientTests {
    final HttpClient http=mock(HttpClient.class);
    final MutableClock clock=new MutableClock(NOW);
    final CandlePayloadMapper mapper=new CandlePayloadMapper(new ObjectMapper(),clock);
    final BinanceCandleRestClient client=new BinanceCandleRestClient(http,mapper,
            properties(List.of(CandleTimeframe.MINUTE_1)),market(),clock,mock(CandleRecoveryStore.class));
    @Test void sendsInclusiveStartAndExclusiveEndWithUtcAndExactLimit() throws Exception {
        respond(200,"[]",Map.of());
        Instant from=NOW.minusSeconds(600),to=NOW.minusSeconds(60);
        client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,9,from,to);
        var request=ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(),any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().uri().getQuery()).isEqualTo("symbol=BTCUSDT&interval=1m&limit=9&startTime="
                +from.toEpochMilli()+"&endTime="+(to.toEpochMilli()-1));
    }
    @Test void recentRequestSharesGateButOmitsTimeBounds() throws Exception {
        respond(200,"[]",Map.of()); client.fetch("BTCUSDT",CandleTimeframe.MONTH_1,250,null,null);
        var request=ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).send(request.capture(),any(HttpResponse.BodyHandler.class));
        assertThat(request.getValue().uri().getQuery()).isEqualTo("symbol=BTCUSDT&interval=1M&limit=250");
    }
    @Test void rateLimitOnRecoveryAlsoBlocksRecentBackfillUntilRetryAfter() throws Exception {
        respond(429,"untrusted response",Map.of("Retry-After",List.of("120")));
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,NOW.minusSeconds(60),NOW))
                .isInstanceOf(BinanceCandleRestClient.RateLimitedException.class);
        clock.now=NOW.plusSeconds(119);
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_5,250,null,null))
                .isInstanceOf(BinanceCandleRestClient.RateLimitedException.class);
        verify(http,times(1)).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
        clock.now=NOW.plusSeconds(120); respond(200,"[]",Map.of());
        assertThat(client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null)).isEmpty();
    }
    @Test void banKeepsConservativeMinimumEvenWhenHeaderIsShorter() throws Exception {
        respond(418,"private body",Map.of("Retry-After",List.of("1")));
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null))
                .isInstanceOfSatisfying(BinanceCandleRestClient.RateLimitedException.class,e ->
                        assertThat(e.retryAt).isEqualTo(NOW.plusSeconds(600)));
    }
    @Test void acceptsHttpDateRetryAfterAndProtectsAgainstOverflow() throws Exception {
        respond(429,"",Map.of("Retry-After",List.of("Wed, 09 Sep 2026 09:00:00 GMT")));
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null))
                .isInstanceOfSatisfying(BinanceCandleRestClient.RateLimitedException.class,e ->
                        assertThat(e.retryAt).isEqualTo(Instant.parse("2026-09-09T09:00:00Z")));
        clock.now=Instant.parse("2026-09-09T09:00:00Z");
        respond(429,"",Map.of("Retry-After",List.of(Long.toString(Long.MAX_VALUE))));
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null))
                .isInstanceOfSatisfying(BinanceCandleRestClient.RateLimitedException.class,e -> assertThat(e.retryAt).isEqualTo(Instant.MAX));
    }
    @Test void rejectsInvalidBoundsAndCountsBeforeHttp() {
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1001,null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,NOW,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,NOW,NOW)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(http);
    }
    @Test void rejectsHttpAndMalformedPayloadErrors() throws Exception {
        respond(503,"not a candle",Map.of());
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null)).isInstanceOf(IOException.class);
        respond(200,"{}",Map.of());
        assertThatThrownBy(() -> client.fetch("BTCUSDT",CandleTimeframe.MINUTE_1,1,null,null)).isInstanceOf(IllegalArgumentException.class);
    }
    private void respond(int status,String body,Map<String,List<String>> headers) throws Exception {
        HttpResponse<String> response=mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status); when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(headers,(a,b)->true));
        when(http.send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class))).thenReturn(response);
    }
}
