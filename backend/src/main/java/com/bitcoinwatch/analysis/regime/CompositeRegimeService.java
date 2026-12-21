package com.bitcoinwatch.analysis.regime;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.derivatives.DerivativesService;
import com.bitcoinwatch.market.environment.EnvironmentService;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.Inputs;

@Service
public class CompositeRegimeService {
    private final CandleQueryService candles;
    private final TrendStateEngine trend;
    private final DerivativesService derivatives;
    private final EnvironmentService environment;
    private final CompositeRegimeEngine engine;
    private final Clock clock;
    public CompositeRegimeService(CandleQueryService candles, TrendStateEngine trend, DerivativesService derivatives,
            EnvironmentService environment, CompositeRegimeEngine engine, Clock marketDataClock) {
        this.candles = candles; this.trend = trend; this.derivatives = derivatives;
        this.environment = environment; this.engine = engine; this.clock = marketDataClock;
    }
    public CompositeRegimeContext context() {
        var at = clock.instant();
        Map<String, List<TrendStateEngine.Candle>> input = new LinkedHashMap<>();
        for (var tf : List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1)) {
            input.put(tf.code(), candles.latest(MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", tf, 251).stream()
                    .map(c -> new TrendStateEngine.Candle(new PriceBar(c.getOpenTime(), c.getOpenPrice(), c.getHighPrice(),
                            c.getLowPrice(), c.getClosePrice(), c.getBaseVolume()), c.getCloseTime(), c.isClosed(), c.getReceivedAt())).toList());
        }
        return engine.analyze(new Inputs(at, "BINANCE_SPOT:BTCUSDT", trend.analyze(input, at),
                derivatives.contextAt(at), environment.contextAt(at), false));
    }
}
