package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class FundingQuoteTests {
    static final Instant NOW = DerivativesWindowsTests.NOW;
    final DerivativesClient http = mock(DerivativesClient.class);
    final ObjectMapper json = new ObjectMapper();
    final DerivativesProperties properties = new DerivativesProperties(true, true, true, Duration.ofSeconds(60), Duration.ofMinutes(3),
            Duration.ofSeconds(8), URI.create("https://fapi.binance.com"), URI.create("https://api.bybit.com"));
    final FundingQuoteClient client = new FundingQuoteClient(http, properties, new DerivativesPayloadMapper(json), json, Clock.fixed(NOW, ZoneOffset.UTC));
    String binance() { return "{\"symbol\":\"BTCUSDT\",\"time\":" + NOW.toEpochMilli() + ",\"nextFundingTime\":" + NOW.plusSeconds(3600).toEpochMilli() + ",\"lastFundingRate\":\"-0.00001234\"}"; }
    String bybit() { return "{\"retCode\":0,\"time\":" + NOW.toEpochMilli() + ",\"result\":{\"category\":\"linear\",\"list\":[{\"symbol\":\"BTCUSDT\",\"fundingRate\":\"0\",\"fundingIntervalHour\":\"8\",\"nextFundingTime\":\"" + NOW.plusSeconds(3600).toEpochMilli() + "\"}]}}"; }
    @Test void parsesCurrentQuotesWithoutTreatingThemAsSettlements() {
        var a = client.parse("BINANCE_FUTURES", binance(), NOW, "https://example.test", null);
        var b = client.parse("BYBIT", bybit(), NOW, "https://example.test", null);
        assertThat(a.rate()).isEqualByComparingTo("-0.00001234"); assertThat(a.intervalMinutes()).isNull();
        assertThat(b.rate()).isZero(); assertThat(b.intervalMinutes()).isEqualTo(480);
        assertThat(a.nextFundingAt()).isEqualTo(NOW.plusSeconds(3600));
        assertThat(b.observedAt()).isEqualTo(NOW);
    }
    @Test void rejectsWrongSymbolCategoryFailuresMissingValuesAndInvalidTimes() {
        for (String payload : new String[]{bybit().replace("BTCUSDT", "ETHUSDT"), bybit().replace("linear", "inverse"),
                bybit().replace("\"retCode\":0", "\"retCode\":10001"), bybit().replace("\"fundingRate\":\"0\"", "\"fundingRate\":\"\""),
                bybit().replace("\"fundingIntervalHour\":\"8\"", "\"fundingIntervalHour\":\"0\"")})
            assertThatThrownBy(() -> client.parse("BYBIT", payload, NOW, "https://example.test", null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> new FundingQuote("BYBIT", NOW.plusSeconds(3), NOW, "source", BigDecimal.ZERO, NOW.plusSeconds(10), 480))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FundingQuote("BYBIT", NOW, NOW, "source", BigDecimal.ZERO, NOW, 480))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void binanceMissingOrFailedMetadataNeverDefaultsToEightHours() throws Exception {
        when(http.get(properties.binanceBaseUri(), "/fapi/v1/premiumIndex?symbol=BTCUSDT")).thenReturn(binance());
        when(http.get(properties.binanceBaseUri(), "/fapi/v1/fundingInfo")).thenReturn("[]");
        assertThat(client.fetch("BINANCE_FUTURES").intervalMinutes()).isNull();
        when(http.get(properties.binanceBaseUri(), "/fapi/v1/fundingInfo")).thenThrow(new java.io.IOException("HTTP 429"));
        assertThat(client.fetch("BINANCE_FUTURES").rate()).isEqualByComparingTo("-0.00001234");
    }
    @Test void bybitOnlyUsesPublicTickerAndItsDeclaredInterval() throws Exception {
        when(http.get(properties.bybitBaseUri(), "/v5/market/tickers?category=linear&symbol=BTCUSDT")).thenReturn(bybit());
        assertThat(client.fetch("BYBIT").intervalMinutes()).isEqualTo(480);
        verify(http).get(properties.bybitBaseUri(), "/v5/market/tickers?category=linear&symbol=BTCUSDT");
        verifyNoMoreInteractions(http);
    }
}
