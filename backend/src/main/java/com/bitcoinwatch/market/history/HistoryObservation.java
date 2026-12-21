package com.bitcoinwatch.market.history;

import java.math.BigDecimal;
import java.time.Instant;

/** Provider definitions and source periods, not display-rounded values or inferred publication times. */
public record HistoryObservation(String provider, String metric, String market, String unit,
        String definitionVersion, String basis, String source, Instant start, Instant end,
        BigDecimal value, Instant receivedAt) { }
