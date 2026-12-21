package com.bitcoinwatch.market;

import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class MarketDataRegistry {

    private static final Logger log = LoggerFactory.getLogger(MarketDataRegistry.class);

    private final List<MarketDataProvider> providers;

    public MarketDataRegistry(List<MarketDataProvider> providers) {
        this.providers = providers.stream()
                .sorted(Comparator.comparing(provider -> provider.id().name()))
                .toList();
    }

    public List<MarketTicker> latestTickers() {
        return providers.stream()
                .flatMap(this::safeTicker)
                .toList();
    }

    public List<ProviderStatus> providerStatuses() {
        return providers.stream().map(this::safeStatus).toList();
    }

    private Stream<MarketTicker> safeTicker(MarketDataProvider provider) {
        try {
            return provider.latestTicker().stream();
        } catch (RuntimeException error) {
            log.warn("Ignoring {} ticker failure: {}", provider.id(), error.getClass().getSimpleName());
            return Stream.empty();
        }
    }

    private ProviderStatus safeStatus(MarketDataProvider provider) {
        try {
            return provider.status();
        } catch (RuntimeException error) {
            log.warn("Reporting {} provider failure: {}", provider.id(), error.getClass().getSimpleName());
            return new ProviderStatus(
                    provider.id(),
                    provider.symbol(),
                    ProviderConnectionState.DEGRADED,
                    true,
                    false,
                    true,
                    null,
                    null,
                    null,
                    0,
                    null,
                    "Provider status unavailable"
            );
        }
    }
}
