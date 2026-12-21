package com.bitcoinwatch.market.environment.extension;

import java.math.BigDecimal;
import java.time.Instant;

/** Read an already collected observation; implementations must not fetch during a dashboard request. */
public interface EnvironmentExtensionProvider {
    enum Kind { GOOGLE_TRENDS, ETF_FLOW, LIQUIDATIONS }
    Kind kind();
    Observation latest();
    /** Scope must distinguish query/region/window, ETF basket, or liquidation venue/side. */
    record Observation(String metricId, String instrument, String scope, BigDecimal value, String unit,
            Instant periodStart, Instant periodEnd, Instant publishedAt, Instant receivedAt,
            String provider, String source, boolean revisionHistoryKnown) { }
}
