package com.bitcoinwatch.market;

import java.time.Instant;
import java.util.List;

public record MarketOverviewResponse(
        Instant generatedAt,
        List<MarketTicker> tickers,
        List<ProviderStatus> providers
) {
}
