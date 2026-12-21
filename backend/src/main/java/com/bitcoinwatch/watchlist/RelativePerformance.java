package com.bitcoinwatch.watchlist;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeMap;

/** Exact common UTC daily closes, no interpolation, bar-count substitution, FX mixing or future endpoints. */
public final class RelativePerformance {
    private RelativePerformance() { }
    public record Close(Instant openTime, BigDecimal price) { }
    public record Comparison(int days, String status, Instant from, Instant through,
            BigDecimal assetReturnPercent, BigDecimal btcReturnPercent, BigDecimal relativePercent) { }
    public static Comparison calculate(List<Close> asset, List<Close> btc, int days, Instant at) {
        if (days != 7 && days != 30) throw new IllegalArgumentException("Unsupported comparison period");
        Instant end = at.truncatedTo(ChronoUnit.DAYS).minus(1, ChronoUnit.DAYS);
        Instant start = end.minus(days, ChronoUnit.DAYS);
        var a = index(asset); var b = index(btc);
        if (a == null || b == null) return missing(days, start, end, "INVALID_HISTORY");
        for (int i = 0; i <= days; i++) {
            Instant day = start.plus(i, ChronoUnit.DAYS);
            if (!a.containsKey(day) || !b.containsKey(day)) return missing(days, start, end, "INSUFFICIENT_HISTORY");
        }
        var mc = MathContext.DECIMAL128;
        var ag = a.get(end).divide(a.get(start), mc);
        var bg = b.get(end).divide(b.get(start), mc);
        return new Comparison(days, "READY", start.plus(1, ChronoUnit.DAYS), end.plus(1, ChronoUnit.DAYS),
                percent(ag), percent(bg), percent(ag.divide(bg, mc)));
    }
    private static TreeMap<Instant, BigDecimal> index(List<Close> closes) {
        var map = new TreeMap<Instant, BigDecimal>();
        for (var c : closes) {
            if (c.openTime() == null || !c.openTime().equals(c.openTime().truncatedTo(ChronoUnit.DAYS))
                    || c.price() == null || c.price().signum() <= 0 || map.put(c.openTime(), c.price()) != null) return null;
        }
        return map;
    }
    public static Comparison missing(int days, Instant start, Instant end, String status) {
        return new Comparison(days, status, start == null ? null : start.plus(1, ChronoUnit.DAYS),
                end == null ? null : end.plus(1, ChronoUnit.DAYS), null, null, null);
    }
    private static BigDecimal percent(BigDecimal growth) { return growth.subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100)); }
}
