package com.bitcoinwatch.market;

import java.util.Optional;

public interface MarketDataProvider {

    MarketDataProviderId id();

    String symbol();

    Optional<MarketTicker> latestTicker();

    ProviderStatus status();
}
