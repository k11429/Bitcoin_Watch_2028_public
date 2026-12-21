package com.bitcoinwatch.market.candle;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.TechnicalIndicators;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/market")
public class MarketStructureController {

    private static final List<CandleTimeframe> REGIME_TIMEFRAMES = List.of(
            CandleTimeframe.HOUR_4,
            CandleTimeframe.DAY_1,
            CandleTimeframe.WEEK_1
    );

    private final CandleQueryService queryService;
    private final TechnicalIndicatorEngine indicatorEngine;
    private final SupportResistanceEngine zoneEngine;
    private final TrendStateEngine trendEngine;
    private final MarketStructureEventService eventService;
    private final Clock clock;

    public MarketStructureController(
            CandleQueryService queryService,
            TechnicalIndicatorEngine indicatorEngine,
            SupportResistanceEngine zoneEngine,
            TrendStateEngine trendEngine,
            MarketStructureEventService eventService,
            Clock marketDataClock
    ) {
        this.queryService = queryService;
        this.indicatorEngine = indicatorEngine;
        this.zoneEngine = zoneEngine;
        this.trendEngine = trendEngine;
        this.eventService = eventService;
        this.clock = marketDataClock;
    }

    @GetMapping("/structure")
    public MarketStructureResponse structure(
            @RequestParam String provider,
            @RequestParam String symbol,
            @RequestParam(defaultValue = "4h") String timeframe,
            @RequestParam(defaultValue = "250") int limit
    ) {
        MarketDataProviderId providerId = provider(provider);
        CandleTimeframe selectedTimeframe = CandleTimeframe.fromCode(timeframe);
        String normalizedSymbol = CandleQueryService.normalizeSymbol(symbol);
        if (limit < 1 || limit > 1000) throw new IllegalArgumentException("limit은 1~1000이어야 합니다.");
        java.time.Instant snapshotAt = clock.instant();
        List<MarketCandle> selectedHistory = queryService.latest(providerId, normalizedSymbol, selectedTimeframe,
                Math.max(limit, MarketStructureEventService.HISTORY_LIMIT));
        List<PriceBar> selectedBars = bars(selectedHistory.stream()
                .skip(Math.max(0, selectedHistory.size() - limit))
                .filter(c -> c.isClosed() && !c.getCloseTime().isAfter(snapshotAt)
                        && !c.getReceivedAt().isAfter(snapshotAt)).toList());
        TechnicalIndicators indicators = indicatorEngine.calculate(selectedBars);

        Map<String, List<TrendStateEngine.Candle>> trendBars = new LinkedHashMap<>();
        for (CandleTimeframe regimeTimeframe : REGIME_TIMEFRAMES) {
            // Trend history must not change when the chart timeframe or chart limit changes.
            List<TrendStateEngine.Candle> timeframeBars = queryService.latest(
                    providerId, normalizedSymbol, regimeTimeframe, 251).stream()
                    .map(c -> new TrendStateEngine.Candle(new PriceBar(c.getOpenTime(), c.getOpenPrice(),
                            c.getHighPrice(), c.getLowPrice(), c.getClosePrice(), c.getBaseVolume()),
                            c.getCloseTime(), c.isClosed(), c.getReceivedAt())).toList();
            trendBars.put(regimeTimeframe.code(), timeframeBars);
        }

        return new MarketStructureResponse(
                snapshotAt,
                providerId,
                normalizedSymbol,
                selectedTimeframe.code(),
                eventService.attach(zoneEngine.analyze(selectedBars, indicators, selectedTimeframe::nextOpenTime),
                        providerId, normalizedSymbol, selectedTimeframe, selectedHistory, snapshotAt),
                trendEngine.analyze(trendBars, snapshotAt)
        );
    }

    private List<PriceBar> bars(List<MarketCandle> candles) {
        return candles.stream()
                .map(candle -> new PriceBar(
                        candle.getOpenTime(),
                        candle.getOpenPrice(),
                        candle.getHighPrice(),
                        candle.getLowPrice(),
                        candle.getClosePrice(),
                        candle.getBaseVolume()))
                .toList();
    }

    private MarketDataProviderId provider(String provider) {
        try {
            return MarketDataProviderId.valueOf(provider.toUpperCase(Locale.ROOT));
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("지원하지 않는 provider입니다: " + provider);
        }
    }
}
