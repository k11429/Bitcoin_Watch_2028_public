package com.bitcoinwatch.market;

import java.time.Clock;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/market")
public class MarketDataController {

    private final MarketDataRegistry registry;
    private final Clock clock;

    public MarketDataController(MarketDataRegistry registry, Clock marketDataClock) {
        this.registry = registry;
        this.clock = marketDataClock;
    }

    @GetMapping("/overview")
    public MarketOverviewResponse overview() {
        return new MarketOverviewResponse(
                clock.instant(),
                registry.latestTickers(),
                registry.providerStatuses()
        );
    }

    @GetMapping("/tickers")
    public List<MarketTicker> tickers() {
        return registry.latestTickers();
    }

    @GetMapping("/providers")
    public List<ProviderStatus> providers() {
        return registry.providerStatuses();
    }
}
