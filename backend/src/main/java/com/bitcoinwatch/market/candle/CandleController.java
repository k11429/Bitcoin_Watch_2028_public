package com.bitcoinwatch.market.candle;

import java.time.Clock;
import java.util.List;
import java.util.Locale;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/market")
public class CandleController {

    private final CandleQueryService queryService;
    private final CandleGapDetector gapDetector;
    private final TechnicalIndicatorEngine indicatorEngine;
    private final Clock clock;

    public CandleController(
            CandleQueryService queryService,
            CandleGapDetector gapDetector,
            TechnicalIndicatorEngine indicatorEngine,
            Clock marketDataClock
    ) {
        this.queryService = queryService;
        this.gapDetector = gapDetector;
        this.indicatorEngine = indicatorEngine;
        this.clock = marketDataClock;
    }

    @GetMapping("/candles")
    public CandleSeriesResponse candles(
            @RequestParam String provider,
            @RequestParam String symbol,
            @RequestParam String timeframe,
            @RequestParam(defaultValue = "250") int limit
    ) {
        MarketDataProviderId providerId = provider(provider);
        CandleTimeframe candleTimeframe = CandleTimeframe.fromCode(timeframe);
        String normalizedSymbol = CandleQueryService.normalizeSymbol(symbol);
        List<MarketCandle> candles = queryService.latest(providerId, normalizedSymbol, candleTimeframe, limit);
        return new CandleSeriesResponse(
                clock.instant(), providerId, normalizedSymbol, candleTimeframe.code(),
                candles.stream().map(CandleResponse::from).toList(),
                gapDetector.detect(candles, candleTimeframe)
        );
    }

    @GetMapping("/indicators")
    public TechnicalIndicatorResponse indicators(
            @RequestParam String provider,
            @RequestParam String symbol,
            @RequestParam String timeframe,
            @RequestParam(defaultValue = "250") int limit
    ) {
        MarketDataProviderId providerId = provider(provider);
        CandleTimeframe candleTimeframe = CandleTimeframe.fromCode(timeframe);
        String normalizedSymbol = CandleQueryService.normalizeSymbol(symbol);
        List<MarketCandle> candles = queryService.latest(providerId, normalizedSymbol, candleTimeframe, limit);
        List<PriceBar> bars = candles.stream()
                .map(candle -> new PriceBar(
                        candle.getOpenTime(), candle.getOpenPrice(), candle.getHighPrice(),
                        candle.getLowPrice(), candle.getClosePrice(), candle.getBaseVolume()))
                .toList();
        return new TechnicalIndicatorResponse(
                clock.instant(), providerId, normalizedSymbol, candleTimeframe.code(), candles.size(),
                candles.isEmpty() ? null : candles.getLast().getOpenTime(), indicatorEngine.calculate(bars)
        );
    }

    private static MarketDataProviderId provider(String value) {
        try {
            return MarketDataProviderId.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("지원하지 않는 provider입니다: " + value);
        }
    }
}
