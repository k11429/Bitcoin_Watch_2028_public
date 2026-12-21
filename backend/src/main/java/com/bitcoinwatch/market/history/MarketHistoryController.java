package com.bitcoinwatch.market.history;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1/market/history")
public class MarketHistoryController {
    private final MarketHistoryStore store;
    private final HistoryRecorder recorder;
    private final RegimeHistoryCollector collector;
    private final Clock clock;
    private static final Set<String> METRICS = Set.of("VIX", "YIELD_10Y", "BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H",
            "MVRV", "ACTIVE_ADDRESSES", "TRANSACTIONS", "FUNDING_RATE", "FUNDING_INTERVAL_MINUTES", "OPEN_INTEREST_BTC", "DERIVATIVE_PRICE");
    private static final Set<String> PROVIDERS = Set.of("CBOE", "US_TREASURY", "FRED_VIX", "FRED_YIELD", "COINGECKO", "COINMETRICS", "BINANCE_FUTURES", "BYBIT");
    public MarketHistoryController(MarketHistoryStore store, HistoryRecorder recorder, RegimeHistoryCollector collector, Clock marketDataClock) {
        this.store = store; this.recorder = recorder; this.collector = collector; this.clock = marketDataClock;
    }
    @GetMapping("/status") public Object status() {
        return Map.of("collectors", store.status(), "storageErrors", recorder.storageErrors(), "regimeCapture", collector.status(),
                "publicationCapture", collector.captureStatus(), "historicalReplayEligible", false);
    }
    @GetMapping("/observations") public Object observations(@RequestParam String metric, @RequestParam String provider,
            @RequestParam String market, @RequestParam Instant from, @RequestParam Instant to,
            @RequestParam(required = false) Instant asOf, @RequestParam(defaultValue = "100") int limit) {
        if (!METRICS.contains(metric) || !PROVIDERS.contains(provider) || !Set.of("US_MACRO", "BTC", "BTCUSDT", "CRYPTO_GLOBAL").contains(market))
            throw new IllegalArgumentException("Unknown history series");
        return store.observations(metric, provider, market, from, to, asOf == null ? clock.instant() : asOf, limit);
    }
    @GetMapping("/regimes") public Object regimes(@RequestParam(defaultValue = "20") int limit) { return store.snapshots(limit); }
    @GetMapping("/regimes/{id}") public Object regime(@PathVariable String id) {
        return store.snapshot(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Map<String, String> invalid() { return Map.of("code", "INVALID_HISTORY_QUERY", "message", "지표·기간·조회 한도를 확인하세요."); }
    @ExceptionHandler(org.springframework.dao.DataAccessException.class) @ResponseStatus(HttpStatus.SERVICE_UNAVAILABLE)
    public Map<String, String> unavailable() { return Map.of("code", "HISTORY_STORAGE_UNAVAILABLE", "message", "이력 저장소 연결을 확인할 수 없습니다."); }
}
