package com.bitcoinwatch.watchlist;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleRecoveryStore;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WatchlistMarketClientTests {
    final Instant at = Instant.parse("2026-09-09T12:00:00Z");
    final HttpClient http = mock(HttpClient.class);
    final CandleRecoveryStore cooldown = mock(CandleRecoveryStore.class);
    final WatchlistMarketClient client = new WatchlistMarketClient(http, JsonMapper.builder().build(), Clock.fixed(at, ZoneOffset.UTC), cooldown);
    @SuppressWarnings("unchecked")
    void response(int status, String body, Map<String, List<String>> headers) throws Exception {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status); when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(headers, (a,b) -> true));
        when(http.send(any(), any(HttpResponse.BodyHandler.class))).thenReturn(response);
    }
    @Test void upbitNumericRateUsesSignedPreviousCloseNotRolling24h() throws Exception {
        response(200, "[{\"market\":\"KRW-ETH\",\"trade_price\":1234.5,\"signed_change_rate\":-0.02,\"trade_timestamp\":" + at.toEpochMilli() + "}]", Map.of());
        var quote = client.quote(WatchlistCatalog.find("UPBIT", "KRW-ETH"));
        assertThat(quote.price()).isEqualByComparingTo("1234.5"); assertThat(quote.changePercent()).isEqualByComparingTo("-2");
        assertThat(quote.changeBasis()).isEqualTo("UTC_PREVIOUS_CLOSE");
    }
    @Test void binanceStringPercentIsNotMultipliedAgain() throws Exception {
        response(200, "{\"symbol\":\"ETHUSDT\",\"lastPrice\":\"123.45\",\"priceChangePercent\":\"2.5\",\"closeTime\":" + at.toEpochMilli() + "}", Map.of());
        assertThat(client.quote(WatchlistCatalog.find("BINANCE_SPOT", "ETHUSDT")).changePercent()).isEqualByComparingTo("2.5");
    }
    @Test void symbolMismatchDoesNotBecomePriceData() throws Exception {
        response(200, "{\"symbol\":\"BTCUSDT\"}", Map.of());
        assertThatThrownBy(() -> client.quote(WatchlistCatalog.find("BINANCE_SPOT", "ETHUSDT"))).isInstanceOf(java.io.IOException.class);
    }
    @Test void listingCacheOnlyIncludesTradingSpotAndReusesResponse() throws Exception {
        response(200, "{\"symbols\":[{\"symbol\":\"ETHUSDT\",\"baseAsset\":\"ETH\",\"quoteAsset\":\"USDT\",\"status\":\"TRADING\",\"isSpotTradingAllowed\":true},{\"symbol\":\"BTCUSDT\",\"status\":\"HALT\",\"isSpotTradingAllowed\":true}]}", Map.of());
        assertThat(client.listings(MarketDataProviderId.BINANCE_SPOT).symbols()).containsExactly("ETHUSDT");
        client.listings(MarketDataProviderId.BINANCE_SPOT);
        verify(http, times(1)).send(any(), any());
    }
    @Test void rateLimitIsPersistedAndSharedCooldownPreventsCalls() throws Exception {
        response(429, "{}", Map.of("Retry-After", List.of("120")));
        assertThatThrownBy(() -> client.quote(WatchlistCatalog.find("UPBIT", "KRW-ETH"))).isInstanceOf(java.io.IOException.class);
        verify(cooldown).blockRequests("UPBIT", at.plusSeconds(120));
        when(cooldown.cooldown("UPBIT")).thenReturn(at.plusSeconds(120));
        assertThatThrownBy(() -> client.quote(WatchlistCatalog.find("UPBIT", "KRW-ETH"))).isInstanceOf(java.io.IOException.class);
        verify(http, times(1)).send(any(), any());
    }
    @Test void upbitCatalogSupportsDynamicNamesAndCautionButNotBtcQuotedMarkets() throws Exception {
        response(200, "[{\"market\":\"KRW-LINK\",\"korean_name\":\"체인링크\",\"market_event\":{\"warning\":true}},{\"market\":\"BTC-LINK\"}]", Map.of());
        var result = client.listings(MarketDataProviderId.UPBIT);
        assertThat(result.symbols()).containsExactly("KRW-LINK");
        assertThat(result.markets().getFirst().name()).isEqualTo("체인링크");
        assertThat(result.cautions()).containsExactly("KRW-LINK");
    }
    @Test void failedCatalogueDoesNotHammerUpstreamOrInventSupportedMarkets() throws Exception {
        response(500, "{}", Map.of());
        assertThatThrownBy(() -> client.listings(MarketDataProviderId.UPBIT)).isInstanceOf(java.io.IOException.class);
        assertThatThrownBy(() -> client.listings(MarketDataProviderId.UPBIT)).isInstanceOf(java.io.IOException.class);
        verify(http, times(1)).send(any(), any());
    }
    @Test void quoteRetainsTurnoverAndRejectsNegativeAmounts() throws Exception {
        response(200, "{\"symbol\":\"LINKUSDT\",\"lastPrice\":\"12.3\",\"priceChangePercent\":\"2.5\",\"quoteVolume\":\"12000\",\"closeTime\":" + at.toEpochMilli() + "}", Map.of());
        assertThat(client.quote(WatchlistCatalog.find("BINANCE_SPOT", "LINKUSDT")).quoteVolume24h()).isEqualByComparingTo("12000");
        response(200, "{\"symbol\":\"LINKUSDT\",\"lastPrice\":\"12.3\",\"priceChangePercent\":\"2.5\",\"quoteVolume\":\"-1\",\"closeTime\":" + at.toEpochMilli() + "}", Map.of());
        assertThatThrownBy(() -> client.quote(WatchlistCatalog.find("BINANCE_SPOT", "LINKUSDT"))).isInstanceOf(java.io.IOException.class);
    }
}
