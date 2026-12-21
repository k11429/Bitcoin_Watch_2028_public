package com.bitcoinwatch.market.history;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;

public final class HistoryBatchMapper {
    private HistoryBatchMapper() { }
    private static final Map<String, String> UNITS = Map.of("VIX", "index", "YIELD_10Y", "%",
            "BTC_DOMINANCE", "%", "ETH_DOMINANCE", "%", "MARKET_CAP", "USD", "VOLUME_24H", "USD",
            "MVRV", "ratio", "ACTIVE_ADDRESSES", "addresses/day", "TRANSACTIONS", "transactions/day");
    public static List<HistoryObservation> environment(EnvironmentSnapshot snapshot) {
        List<HistoryObservation> result = new ArrayList<>();
        snapshot.series().forEach((metric, points) -> {
            if (!UNITS.containsKey(metric)) throw new IllegalArgumentException("Unknown history metric");
            boolean global = List.of("BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H").contains(metric);
            String market = global ? "CRYPTO_GLOBAL" : List.of("VIX", "YIELD_10Y").contains(metric) ? "US_MACRO" : "BTC";
            for (var p : points) if (!p.end().isAfter(snapshot.receivedAt())) {
                result.add(new HistoryObservation(snapshot.sourceProvider(), metric, market, UNITS.get(metric),
                        "environment-observation-v1", metric.equals("VOLUME_24H") ? "rolling-24h" : global ? "snapshot" : "daily",
                        snapshot.sourceUrl() == null ? global ? "https://api.coingecko.com/api/v3/global" : "https://community-api.coinmetrics.io/v4/timeseries/asset-metrics" : snapshot.sourceUrl(),
                        p.start(), p.end(), p.value(), snapshot.receivedAt()));
            }
        });
        return List.copyOf(result);
    }
    public static List<HistoryObservation> derivatives(DerivativesSnapshot snapshot) {
        List<HistoryObservation> result = new ArrayList<>();
        add(result, snapshot, "FUNDING_RATE", "ratio", "settled-rate", snapshot.funding());
        add(result, snapshot, "OPEN_INTEREST_BTC", "BTC", snapshot.openInterestBasis(), snapshot.openInterestBtc());
        add(result, snapshot, "DERIVATIVE_PRICE", "USDT", "5m-open", snapshot.pricesUsdt());
        // Append-only versions retain what coverage was actually known at each receipt; no historical default interval.
        for (var schedule : snapshot.fundingSchedules()) if (!schedule.receivedAt().isAfter(snapshot.receivedAt())) {
            result.add(new HistoryObservation(snapshot.provider(), "FUNDING_INTERVAL_MINUTES", schedule.symbol(), "minutes",
                    "funding-interval-metadata-v1", schedule.effectiveFrom() == null ? "continuously-observed-current" : "published-effective-range",
                    schedule.source(), schedule.effectiveFrom() == null ? schedule.observedFrom() : schedule.effectiveFrom(),
                    schedule.receivedAt(), java.math.BigDecimal.valueOf(schedule.intervalMinutes()), snapshot.receivedAt()));
        }
        return List.copyOf(result);
    }
    private static void add(List<HistoryObservation> out, DerivativesSnapshot s, String metric, String unit,
            String basis, List<DerivativesSnapshot.Point> points) {
        for (var p : points) if (!p.at().isAfter(s.receivedAt())) out.add(new HistoryObservation(s.provider(), metric,
                "BTCUSDT", unit, "derivatives-observation-v1", basis, s.source() == null ? "" : s.source(),
                p.at(), p.at(), p.value(), s.receivedAt()));
    }
}
