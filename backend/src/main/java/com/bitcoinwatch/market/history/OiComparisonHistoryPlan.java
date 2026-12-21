package com.bitcoinwatch.market.history;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Bounded, rolling coverage audit; the forward outage-recovery cursor is never rewound. */
public final class OiComparisonHistoryPlan {
    private OiComparisonHistoryPlan() { }
    public record Range(Instant from, Instant to) {
        boolean contains(Instant at) { return !at.isBefore(from) && at.isBefore(to); }
    }
    public static Instant from(Instant now) { return now.minus(Duration.ofDays(8)).truncatedTo(ChronoUnit.HOURS); }
    public static List<Range> missing(Instant now, Set<Instant> observed, List<Range> pending) {
        Instant end = HistoryRecoveryPlan.target("BINANCE_FUTURES", now);
        var result = new ArrayList<Range>();
        Instant at = from(now);
        while (at.isBefore(end) && result.size() < 32) {
            if (covered(at, observed, pending)) { at = at.plusSeconds(300); continue; }
            Instant start = at, pageEnd = start.plus(Duration.ofHours(8));
            do { at = at.plusSeconds(300); }
            while (at.isBefore(end) && at.isBefore(pageEnd) && !covered(at, observed, pending));
            result.add(new Range(start, at));
        }
        return List.copyOf(result);
    }
    private static boolean covered(Instant at, Set<Instant> observed, List<Range> pending) {
        return observed.contains(at) || pending.stream().anyMatch(r -> r.contains(at));
    }
}
