package com.bitcoinwatch.market.history;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/** All ranges are [from, to). A cursor means scanned, not proven complete. */
public final class HistoryRecoveryPlan {
    private HistoryRecoveryPlan() { }
    public record Window(Instant from, Instant to, Instant skippedFrom) { }
    public static boolean derivatives(String collector) { return List.of("BINANCE_FUTURES", "BYBIT").contains(collector); }
    public static Instant floor(String collector, Instant now) {
        return now.minus(Duration.ofDays(derivatives(collector) ? 28 : 366)).truncatedTo(ChronoUnit.DAYS);
    }
    public static Instant target(String collector, Instant now) {
        return derivatives(collector) ? Instant.ofEpochSecond((now.getEpochSecond() / 300 - 2) * 300)
                : now.minus(Duration.ofDays(2)).truncatedTo(ChronoUnit.DAYS);
    }
    public static Window next(String collector, Instant cursor, boolean initial, Instant now) {
        boolean derivative = derivatives(collector);
        Instant bootstrap = derivative ? now.minus(Duration.ofHours(25)).truncatedTo(ChronoUnit.HOURS)
                : now.minus(Duration.ofDays(35)).truncatedTo(ChronoUnit.DAYS);
        Instant from = cursor == null ? bootstrap : cursor;
        if (initial) {
            from = from.minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.DAYS);
            if (bootstrap.isBefore(from)) from = bootstrap;
        }
        Instant floor = floor(collector, now), skipped = from.isBefore(floor) ? from : null;
        if (skipped != null) from = floor;
        Instant target = target(collector, now);
        if (!from.isBefore(target)) return null;
        Instant to = from.plus(derivative ? Duration.ofHours(8) : Duration.ofDays(30));
        if (!derivative) {
            Instant yearEnd = from.atZone(java.time.ZoneOffset.UTC).toLocalDate().withDayOfYear(1).plusYears(1)
                    .atStartOfDay().toInstant(java.time.ZoneOffset.UTC);
            if (yearEnd.isBefore(to)) to = yearEnd;
        }
        if (target.isBefore(to)) to = target;
        return new Window(from, to, skipped);
    }
    public static String coverage(String collector, Window window, List<HistoryObservation> points) {
        if (derivatives(collector)) {
            for (String metric : List.of("OPEN_INTEREST_BTC", "DERIVATIVE_PRICE")) {
                var dates = points.stream().filter(p -> p.metric().equals(metric)).map(HistoryObservation::end)
                        .collect(java.util.stream.Collectors.toSet());
                long first = Math.floorDiv(window.from().getEpochSecond() + 299, 300) * 300;
                for (Instant at = Instant.ofEpochSecond(first); at.isBefore(window.to()); at = at.plusSeconds(300))
                    if (!dates.contains(at)) return "MISSING_OBSERVATIONS";
            }
            // Funding schedules can change: never manufacture expected settlement timestamps.
            if (Duration.between(window.from(), window.to()).toHours() >= 24
                    && points.stream().noneMatch(p -> p.metric().equals("FUNDING_RATE"))) return "MISSING_OBSERVATIONS";
            return "FETCHED";
        }
        if (collector.equals("COINMETRICS")) {
            for (String metric : List.of("MVRV", "ACTIVE_ADDRESSES", "TRANSACTIONS")) {
                var dates = points.stream().filter(p -> p.metric().equals(metric)).map(HistoryObservation::start)
                        .collect(java.util.stream.Collectors.toSet());
                for (Instant at = window.from(); at.isBefore(window.to()); at = at.plusSeconds(86400))
                    if (!dates.contains(at)) return "MISSING_OBSERVATIONS";
            }
        }
        // Macro holidays are not zeroes or provable missing observations without a trading calendar.
        return points.isEmpty() && Duration.between(window.from(), window.to()).toDays() >= 7 ? "NO_SOURCE_DATA" : "FETCHED";
    }
}
