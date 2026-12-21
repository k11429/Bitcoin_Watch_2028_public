package com.bitcoinwatch.investment;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.regime.CompositeRegimeService;
import com.bitcoinwatch.analysis.signal.SignalEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class InvestmentEvidenceService {
    private final CandleQueryService candles;
    private final CompositeRegimeService regimes;
    private final SignalEngine signals;
    private final TrendStateEngine trends;
    private final TechnicalIndicatorEngine technical;
    private final SupportResistanceEngine zones;
    public InvestmentEvidenceService(CandleQueryService candles, CompositeRegimeService regimes, SignalEngine signals,
            TrendStateEngine trends, TechnicalIndicatorEngine technical, SupportResistanceEngine zones) {
        this.candles = candles; this.regimes = regimes; this.signals = signals; this.trends = trends; this.technical = technical; this.zones = zones;
    }
    public InvestmentDecisionEngine.Evidence capture(InvestmentPlan plan) {
        var regime = regimes.context();
        var at = regime.asOf();
        Map<String, List<TrendStateEngine.Candle>> series = new LinkedHashMap<>();
        for (var timeframe : List.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1)) {
            series.put(timeframe.code(), candles.latest(MarketDataProviderId.valueOf(plan.provider()), plan.symbol(), timeframe, 251).stream()
                    .map(c -> new TrendStateEngine.Candle(new PriceBar(c.getOpenTime(), c.getOpenPrice(), c.getHighPrice(),
                            c.getLowPrice(), c.getClosePrice(), c.getBaseVolume()), c.getCloseTime(), c.isClosed(), c.getReceivedAt())).toList());
        }
        var trend = trends.analyze(series, at);
        var bars = series.get("4h").stream().map(c -> new SignalEngine.Bar(c.bar(), c.closeTime(), c.receivedAt(), c.closed())).toList();
        var validation = signals.evaluate(bars, regime, plan.market());
        boolean ready = validation.technicalSubtotal() != null;
        var closed = bars.stream().filter(c -> c.closed() && !c.closeTime().isAfter(at) && !c.receivedAt().isAfter(at))
                .sorted(java.util.Comparator.comparing(c -> c.prices().openTime())).toList();
        var selected = closed.subList(Math.max(0, closed.size() - 200), closed.size()).stream().map(SignalEngine.Bar::prices).toList();
        var structure = ready ? zones.analyze(selected, technical.calculate(selected), CandleTimeframe.HOUR_4::nextOpenTime) : null;
        java.math.BigDecimal price = ready ? selected.getLast().close() : null;
        var support = !ready ? null : structure.supports().stream().filter(z -> z.upper().compareTo(price) <= 0)
                .map(z -> z.upper()).max(java.math.BigDecimal::compareTo).orElse(null);
        var resistance = !ready ? null : structure.resistances().stream().filter(z -> z.lower().compareTo(price) >= 0)
                .map(z -> z.lower()).min(java.math.BigDecimal::compareTo).orElse(null);
        return new InvestmentDecisionEngine.Evidence(at, plan.market(), ready, price, ready ? selected.get(selected.size() - 2).close() : null,
                validation.candleThrough(), horizon(trend, "1d"), horizon(trend, "1w"), regime.quality(), regime.risk(), regime.snapshotId(),
                validation.inputHash(), trend.ruleVersion(), regime.ruleVersion(), support, resistance, validation.limitations());
    }
    private InvestmentDecisionEngine.Horizon horizon(com.bitcoinwatch.analysis.structure.TrendStateResult trend, String timeframe) {
        return trend.timeframes().stream().filter(h -> h.timeframe().equals(timeframe)).findFirst()
                .map(h -> new InvestmentDecisionEngine.Horizon(timeframe, h.status(), h.state(), h.score(), h.asOf())).orElse(null);
    }
}
