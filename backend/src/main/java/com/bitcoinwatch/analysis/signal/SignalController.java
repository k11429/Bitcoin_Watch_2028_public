package com.bitcoinwatch.analysis.signal;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.regime.CompositeRegimeService;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SignalController {
    private final CandleQueryService candles;
    private final CompositeRegimeService regimes;
    private final SignalEngine engine;
    public SignalController(CandleQueryService candles, CompositeRegimeService regimes, SignalEngine engine) {
        this.candles = candles; this.regimes = regimes; this.engine = engine;
    }
    @GetMapping("/api/v1/market/signal")
    public ResponseEntity<SignalEngine.Result> get(@RequestParam Map<String, String> query) {
        if (!query.isEmpty()) throw new IllegalArgumentException("첫 Signal은 Binance BTCUSDT 4시간 기준이며 매개변수를 받지 않습니다.");
        var regime = regimes.context();
        var bars = candles.latest(MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", CandleTimeframe.HOUR_4, 251).stream()
                .map(c -> new SignalEngine.Bar(new PriceBar(c.getOpenTime(), c.getOpenPrice(), c.getHighPrice(), c.getLowPrice(),
                        c.getClosePrice(), c.getBaseVolume()), c.getCloseTime(), c.getReceivedAt(), c.isClosed())).toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(engine.evaluate(bars, regime));
    }
}
