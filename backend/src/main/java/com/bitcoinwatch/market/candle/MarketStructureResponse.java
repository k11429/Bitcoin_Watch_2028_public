package com.bitcoinwatch.market.candle;

import java.time.Instant;

import com.bitcoinwatch.analysis.structure.MarketRegimeResult;
import com.bitcoinwatch.analysis.structure.MarketRegime;
import com.bitcoinwatch.analysis.structure.TimeframeRegimeEvidence;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.bitcoinwatch.analysis.structure.SupportResistanceResult;
import com.bitcoinwatch.market.MarketDataProviderId;

public record MarketStructureResponse(
        Instant asOf,
        MarketDataProviderId provider,
        String symbol,
        String timeframe,
        SupportResistanceResult zones,
        TrendStateResult trendState
) {
    /** Transitional field for older clients. Scores use trendState.ruleVersion, not the old MA rules. */
    @Deprecated
    @JsonProperty("regime")
    public MarketRegimeResult regime() {
        return new MarketRegimeResult(trendState.asOf(), legacyState(trendState.state()), trendState.score(),
                "[추세 상태 · 호환 필드] " + trendState.summary(), trendState.timeframes().stream()
                .map(e -> new TimeframeRegimeEvidence(e.timeframe(), e.score(), legacyState(e.state()).name(),
                        e.close(), value(e, "price-ma120"), value(e, "price-ma200"), value(e, "ma120-slope"),
                        java.util.stream.Stream.concat(e.contributions().stream().map(c -> c.label() + ": " + c.explanation()),
                                e.warnings().stream()).toList())).toList());
    }

    private static java.math.BigDecimal value(TrendStateResult.TimeframeEvidence evidence, String id) {
        return evidence.contributions().stream().filter(c -> c.id().equals(id))
                .map(TrendStateResult.Contribution::value).filter(java.util.Objects::nonNull).findFirst().orElse(null);
    }

    private static MarketRegime legacyState(String state) {
        return switch (state) {
            case "STRONG_UPTREND" -> MarketRegime.STRONG_BULL;
            case "UPTREND" -> MarketRegime.BULL;
            case "SIDEWAYS" -> MarketRegime.NEUTRAL;
            case "DOWNTREND" -> MarketRegime.RISK_OFF;
            case "STRONG_DOWNTREND" -> MarketRegime.BEAR;
            default -> MarketRegime.INSUFFICIENT_DATA;
        };
    }
}
