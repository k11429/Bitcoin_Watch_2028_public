package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CandleRecoveryController {
    record Response(Instant generatedAt, boolean enabled, boolean running, boolean storageUnavailable,
                    long tickerStaleAfterMillis, List<CandleRecoveryStore.Key> configuredSeries,
                    List<CandleRecoveryStore.State> states, List<CandleRecoveryStore.Gap> gaps) { }
    private final CandleRecoveryStore store;
    private final Clock clock;
    private final CandleHistoryRecovery recovery;
    private final CandleDataProperties properties;
    private final MarketDataProperties market;
    CandleRecoveryController(CandleRecoveryStore store, Clock marketDataClock, CandleHistoryRecovery recovery,
            CandleDataProperties properties, MarketDataProperties market) {
        this.store=store; this.clock=marketDataClock; this.recovery=recovery; this.properties=properties; this.market=market;
    }
    @GetMapping("/api/v1/market/candles/recovery")
    Response status() {
        var configured=properties.timeframes().stream().distinct().flatMap(tf -> List.of(
                new CandleRecoveryStore.Key(MarketDataProviderId.BINANCE_SPOT,market.binance().symbol(),tf),
                new CandleRecoveryStore.Key(MarketDataProviderId.UPBIT,market.upbit().symbol(),tf)).stream()).toList();
        try {
            return new Response(clock.instant(),recovery.isEnabled(),recovery.isRunning(),false,
                    market.staleAfter().toMillis(),configured,store.states(),store.gaps());
        } catch (DataAccessException unavailable) {
            // Never expose database error text or turn missing rows into a healthy empty result.
            return new Response(clock.instant(),recovery.isEnabled(),recovery.isRunning(),true,
                    market.staleAfter().toMillis(),configured,List.of(),List.of());
        }
    }
}
