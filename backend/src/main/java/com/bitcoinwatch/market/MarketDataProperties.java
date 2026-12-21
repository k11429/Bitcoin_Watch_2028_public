package com.bitcoinwatch.market;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.market-data")
public record MarketDataProperties(
        boolean enabled,
        Duration staleAfter,
        Duration heartbeatInterval,
        Duration connectTimeout,
        Duration initialRetryDelay,
        Duration maxRetryDelay,
        ProviderSettings binance,
        ProviderSettings upbit
) {
    public record ProviderSettings(String symbol, URI restUri, URI websocketUri) {
    }
}
