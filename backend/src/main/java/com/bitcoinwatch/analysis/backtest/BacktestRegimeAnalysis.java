package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.timing.TimingEngine;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Read-only attribution of an existing simulation, using only prices known before each evaluated bar. */
public final class BacktestRegimeAnalysis {
    public static final String VERSION = "btc-backtest-regimes-v1";
    public static final String CLASSIFIER = "btc-price-regime-ma60-slope5-v1";
    public static final List<String> STATES = List.of("UP", "DOWN", "MIXED", "UNKNOWN");
    private static final MathContext MC = MathContext.DECIMAL128;
    public record Evidence(Instant asOf, Double price, Double ma60, Double previousMa60) {}
    public record Classification(String state, Evidence evidence) {}
    // Indexes refer to the shared equity path: start inclusive, end exclusive for evaluated bars.
    public record Segment(String state, int startIndex, int endIndex, Instant from, Instant through, Evidence evidence) {}
    public record Group(String state, int bars, int episodes, int heldBars, double contributionPp,
            int entries, int completedTrades, int wins, int losses, int breakevens, int openTrades,
            Double winRate, String assessment) {}
    public record Strategy(String id, List<Group> groups) {}
    public record Analysis(String version, String classifier, String timeframe, int averageBars, int slopeBars,
            List<Segment> segments, List<Strategy> strategies) {}

    private BacktestRegimeAnalysis() {}

    static Classification classify(List<TimingEngine.Bar> bars, int through) {
        Instant at = bars.get(through).closeTime();
        if (through < 64) return new Classification("UNKNOWN", new Evidence(at, null, null, null));
        BigDecimal current = BigDecimal.ZERO, previous = BigDecimal.ZERO;
        for (int j = 0; j < 60; j++) {
            current = current.add(bars.get(through - j).prices().close());
            previous = previous.add(bars.get(through - 5 - j).prices().close());
        }
        BigDecimal price = bars.get(through).prices().close();
        int position = price.multiply(BigDecimal.valueOf(60)).compareTo(current);
        int slope = current.compareTo(previous);
        String state = position > 0 && slope > 0 ? "UP" : position < 0 && slope < 0 ? "DOWN" : "MIXED";
        return new Classification(state, new Evidence(at, price.doubleValue(),
                current.divide(BigDecimal.valueOf(60), MC).doubleValue(), previous.divide(BigDecimal.valueOf(60), MC).doubleValue()));
    }

    static Analysis analyze(String timeframe, List<TimingEngine.Bar> bars, int first, List<BacktestEngine.Strategy> strategies) {
        int length = bars.size() - first - 1;
        var classified = new ArrayList<Classification>(length);
        var segments = new ArrayList<Segment>();
        for (int j = 0; j < length; j++) {
            var c = classify(bars, first + j);
            classified.add(c);
            var b = bars.get(first + j + 1);
            if (!segments.isEmpty() && segments.getLast().state().equals(c.state())) {
                var old = segments.removeLast();
                segments.add(new Segment(old.state(), old.startIndex(), j + 1, old.from(), b.closeTime(), old.evidence()));
            } else segments.add(new Segment(c.state(), j, j + 1, b.prices().openTime(), b.closeTime(), c.evidence()));
        }
        var results = new ArrayList<Strategy>();
        for (var s : strategies) {
            int[] counts = new int[4], episodes = new int[4], held = new int[4], entries = new int[4],
                    completed = new int[4], wins = new int[4], losses = new int[4], even = new int[4], open = new int[4];
            double[] contributions = new double[4];
            for (var segment : segments) episodes[STATES.indexOf(segment.state())]++;
            int tradeIndex = 0;
            for (int j = 0; j < length; j++) {
                int group = STATES.indexOf(classified.get(j).state());
                counts[group]++;
                contributions[group] += (s.equity().get(j + 1).value() - s.equity().get(j).value()) * 100;
                Instant at = bars.get(first + j + 1).prices().openTime();
                while (tradeIndex < s.trades().size() && s.trades().get(tradeIndex).closed()
                        && !s.trades().get(tradeIndex).exitAt().isAfter(at)) tradeIndex++;
                if (tradeIndex < s.trades().size()) {
                    var t = s.trades().get(tradeIndex);
                    if (!t.entryAt().isAfter(at)) held[group]++;
                    if (!t.entryAt().equals(at)) continue;
                    entries[group]++;
                    if (!t.closed()) { open[group]++; continue; }
                    completed[group]++;
                    if (t.netReturnPercent() > 0) wins[group]++;
                    else if (t.netReturnPercent() < 0) losses[group]++;
                    else even[group]++;
                }
            }
            var groups = new ArrayList<Group>();
            for (int g = 0; g < 4; g++) groups.add(new Group(STATES.get(g), counts[g], episodes[g], held[g], contributions[g],
                    entries[g], completed[g], wins[g], losses[g], even[g], open[g],
                    completed[g] == 0 ? null : 100.0 * wins[g] / completed[g],
                    counts[g] == 0 ? "NO_PERIOD" : entries[g] == 0 ? "NO_ENTRY" : completed[g] < 30 ? "SMALL_SAMPLE" : "HISTORICAL_ONLY"));
            results.add(new Strategy(s.id(), List.copyOf(groups)));
        }
        return new Analysis(VERSION, CLASSIFIER, timeframe, 60, 5, List.copyOf(segments), List.copyOf(results));
    }
}
