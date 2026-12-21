package com.bitcoinwatch.market.environment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public record EnvironmentSnapshot(String provider, Instant receivedAt, Map<String, List<Point>> series,
        String sourceProvider, String sourceUrl, List<String> warnings) {
    public EnvironmentSnapshot(String provider, Instant receivedAt, Map<String, List<Point>> series) {
        this(provider, receivedAt, series, provider, switch (provider) {
            case "FRED_VIX" -> "https://fred.stlouisfed.org/series/VIXCLS";
            case "FRED_YIELD" -> "https://fred.stlouisfed.org/series/DGS10";
            default -> null;
        }, List.of());
    }
    public EnvironmentSnapshot {
        series = series.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, e -> List.copyOf(e.getValue())));
        warnings = List.copyOf(warnings);
    }
    public record Point(Instant start, Instant end, BigDecimal value) { }
}
