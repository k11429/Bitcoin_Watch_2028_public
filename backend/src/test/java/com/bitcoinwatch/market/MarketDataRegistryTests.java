package com.bitcoinwatch.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class MarketDataRegistryTests {

    @Test
    void isolatesOneProviderFailureFromHealthyMarketData() {
        MarketDataRegistry registry = new MarketDataRegistry(List.of(
                new FailingProvider(),
                new HealthyProvider()
        ));

        assertThat(registry.latestTickers())
                .singleElement()
                .extracting(MarketTicker::provider)
                .isEqualTo(MarketDataProviderId.UPBIT);
        assertThat(registry.providerStatuses())
                .extracting(ProviderStatus::state)
                .containsExactly(ProviderConnectionState.DEGRADED, ProviderConnectionState.LIVE);
    }

    private static final class FailingProvider implements MarketDataProvider {
        @Override
        public MarketDataProviderId id() {
            return MarketDataProviderId.BINANCE_SPOT;
        }

        @Override
        public String symbol() {
            return "BTCUSDT";
        }

        @Override
        public Optional<MarketTicker> latestTicker() {
            throw new IllegalStateException("simulated failure");
        }

        @Override
        public ProviderStatus status() {
            throw new IllegalStateException("simulated failure");
        }
    }

    private static final class HealthyProvider implements MarketDataProvider {
        private static final Instant NOW = Instant.parse("2026-09-08T00:00:00Z");

        @Override
        public MarketDataProviderId id() {
            return MarketDataProviderId.UPBIT;
        }

        @Override
        public String symbol() {
            return "KRW-BTC";
        }

        @Override
        public Optional<MarketTicker> latestTicker() {
            return Optional.of(new MarketTicker(
                    id(), symbol(), "BTC", "KRW", BigDecimal.valueOf(100_000_000),
                    BigDecimal.ZERO, BigDecimal.ONE, NOW, NOW, MarketDataTransport.WEBSOCKET
            ));
        }

        @Override
        public ProviderStatus status() {
            return new ProviderStatus(
                    id(), symbol(), ProviderConnectionState.LIVE, true, true, false,
                    0L, NOW, NOW, 0, null, null
            );
        }
    }
}
