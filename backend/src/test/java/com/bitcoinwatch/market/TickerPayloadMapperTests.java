package com.bitcoinwatch.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class TickerPayloadMapperTests {

    private static final Instant RECEIVED_AT = Instant.parse("2026-09-08T00:00:01Z");
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
    private final MarketDataProperties properties = properties();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void shutDownScheduler() {
        scheduler.shutdownNow();
    }

    @Test
    void mapsBinanceRestAndWebSocketPayloadsToCanonicalTicker() throws Exception {
        BinanceMarketDataProvider provider = new BinanceMarketDataProvider(
                HttpClient.newHttpClient(), scheduler, properties,
                Clock.fixed(RECEIVED_AT, ZoneOffset.UTC), objectMapper
        );

        MarketTicker rest = provider.parseRestTicker("""
                {"symbol":"BTCUSDT","lastPrice":"56000.50","priceChangePercent":"2.50",
                 "quoteVolume":"123456789.12","closeTime":1788825600000}
                """);
        MarketTicker websocket = provider.parseWebSocketTicker("""
                {"e":"24hrTicker","E":1788825600500,"s":"BTCUSDT","c":"56001.25",
                 "P":"2.75","q":"123500000.00"}
                """);

        assertThat(rest.price()).isEqualByComparingTo("56000.50");
        assertThat(rest.signedChangeRate24h()).isEqualByComparingTo("0.0250");
        assertThat(rest.transport()).isEqualTo(MarketDataTransport.REST);
        assertThat(websocket.price()).isEqualByComparingTo("56001.25");
        assertThat(websocket.signedChangeRate24h()).isEqualByComparingTo("0.0275");
        assertThat(websocket.transport()).isEqualTo(MarketDataTransport.WEBSOCKET);
    }

    @Test
    void mapsUpbitRestAndWebSocketPayloadsToCanonicalTicker() throws Exception {
        UpbitMarketDataProvider provider = new UpbitMarketDataProvider(
                HttpClient.newHttpClient(), scheduler, properties,
                Clock.fixed(RECEIVED_AT, ZoneOffset.UTC), objectMapper
        );

        MarketTicker rest = provider.parseRestTicker("""
                [{"market":"KRW-BTC","trade_price":78000000,"signed_change_rate":-0.0123,
                  "acc_trade_price_24h":456789012345,"timestamp":1788825600000}]
                """);
        MarketTicker websocket = provider.parseWebSocketTicker("""
                {"type":"ticker","code":"KRW-BTC","trade_price":78010000,
                 "signed_change_rate":-0.0119,"acc_trade_price_24h":456800000000,
                 "timestamp":1788825600500}
                """);

        assertThat(rest.price()).isEqualByComparingTo("78000000");
        assertThat(rest.quoteAsset()).isEqualTo("KRW");
        assertThat(rest.transport()).isEqualTo(MarketDataTransport.REST);
        assertThat(websocket.price()).isEqualByComparingTo("78010000");
        assertThat(websocket.signedChangeRate24h()).isEqualByComparingTo("-0.0119");
        assertThat(websocket.transport()).isEqualTo(MarketDataTransport.WEBSOCKET);
    }

    private static MarketDataProperties properties() {
        return new MarketDataProperties(
                false,
                Duration.ofSeconds(15),
                Duration.ofSeconds(30),
                Duration.ofSeconds(10),
                Duration.ofSeconds(1),
                Duration.ofMinutes(1),
                new MarketDataProperties.ProviderSettings(
                        "BTCUSDT", URI.create("https://example.test/binance"), URI.create("wss://example.test/binance")
                ),
                new MarketDataProperties.ProviderSettings(
                        "KRW-BTC", URI.create("https://example.test/upbit"), URI.create("wss://example.test/upbit")
                )
        );
    }
}
