package com.bitcoinwatch.analysis.structure;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.UnaryOperator;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicators;
import org.springframework.stereotype.Component;

@Component
public class SupportResistanceEngine {

    private static final int PIVOT_WINDOW = 2;
    private static final double MINIMUM_ZONE_PERCENT = 0.0025;

    /** bars must contain only completed candles available at the caller's snapshot. */
    public SupportResistanceResult analyze(List<PriceBar> bars, TechnicalIndicators indicators,
            UnaryOperator<Instant> candleEnd) {
        if (bars == null || bars.isEmpty()) {
            return new SupportResistanceResult(null, null, List.of(), List.of());
        }
        double currentPrice = value(bars.getLast().close());
        double averageVolume = bars.stream().mapToDouble(bar -> value(bar.volume())).average().orElse(0);
        double atr = indicators.atr14() == null
                ? averageRange(bars)
                : value(indicators.atr14());
        List<Pivot> pivots = findConfirmedPivots(bars, Math.max(atr, currentPrice * 0.001), candleEnd);
        List<ZoneCluster> clusters = cluster(pivots, Math.max(atr * 0.4, currentPrice * MINIMUM_ZONE_PERCENT));

        List<SupportResistanceZone> zones = clusters.stream()
                .map(cluster -> toZone(cluster, bars, indicators, averageVolume, atr, currentPrice))
                .sorted(Comparator
                        .comparingDouble((SupportResistanceZone zone) -> Math.abs(value(zone.midpoint()) - currentPrice))
                        .thenComparing(Comparator.comparingInt(SupportResistanceZone::score).reversed()))
                .toList();

        List<SupportResistanceZone> supports = zones.stream()
                .filter(zone -> zone.type() == ZoneType.SUPPORT)
                .filter(zone -> value(zone.midpoint()) <= currentPrice)
                .limit(3)
                .toList();
        List<SupportResistanceZone> resistances = zones.stream()
                .filter(zone -> zone.type() == ZoneType.RESISTANCE)
                .filter(zone -> value(zone.midpoint()) >= currentPrice)
                .limit(3)
                .toList();
        return new SupportResistanceResult(candleEnd.apply(bars.getLast().openTime()), decimal(currentPrice), supports, resistances);
    }

    private List<Pivot> findConfirmedPivots(List<PriceBar> bars, double atr, UnaryOperator<Instant> candleEnd) {
        List<Pivot> pivots = new ArrayList<>();
        for (int index = PIVOT_WINDOW; index < bars.size() - PIVOT_WINDOW; index++) {
            boolean continuous = true;
            for (int i = index - PIVOT_WINDOW + 1; i <= index + PIVOT_WINDOW; i++) {
                continuous &= candleEnd.apply(bars.get(i - 1).openTime()).equals(bars.get(i).openTime());
            }
            if (!continuous) continue;
            PriceBar candidate = bars.get(index);
            boolean support = true;
            boolean resistance = true;
            boolean strictlyLower = false;
            boolean strictlyHigher = false;
            for (int offset = -PIVOT_WINDOW; offset <= PIVOT_WINDOW; offset++) {
                if (offset == 0) continue;
                PriceBar neighbor = bars.get(index + offset);
                int lowComparison = candidate.low().compareTo(neighbor.low());
                int highComparison = candidate.high().compareTo(neighbor.high());
                support &= lowComparison <= 0;
                resistance &= highComparison >= 0;
                strictlyLower |= lowComparison < 0;
                strictlyHigher |= highComparison > 0;
            }
            int confirmationIndex = index + PIVOT_WINDOW;
            Instant confirmedAt = candleEnd.apply(bars.get(confirmationIndex).openTime());
            if (support && strictlyLower) {
                pivots.add(pivot(ZoneType.SUPPORT, index, confirmationIndex, candidate.low(), confirmedAt, bars, atr));
            }
            if (resistance && strictlyHigher) {
                pivots.add(pivot(ZoneType.RESISTANCE, index, confirmationIndex, candidate.high(), confirmedAt, bars, atr));
            }
        }
        return pivots;
    }

    private Pivot pivot(
            ZoneType type,
            int index,
            int confirmationIndex,
            BigDecimal price,
            Instant confirmedAt,
            List<PriceBar> bars,
            double atr
    ) {
        double pivotPrice = value(price);
        double confirmationClose = value(bars.get(confirmationIndex).close());
        double favorableMove = type == ZoneType.SUPPORT
                ? Math.max(0, confirmationClose - pivotPrice)
                : Math.max(0, pivotPrice - confirmationClose);
        return new Pivot(
                type,
                index,
                pivotPrice,
                bars.get(index).openTime(),
                confirmedAt,
                value(bars.get(index).volume()),
                atr <= 0 ? 0 : favorableMove / atr
        );
    }

    private List<ZoneCluster> cluster(List<Pivot> pivots, double tolerance) {
        List<ZoneCluster> clusters = new ArrayList<>();
        pivots.stream()
                .sorted(Comparator.comparing(Pivot::confirmedAt))
                .forEach(pivot -> {
                    ZoneCluster nearest = clusters.stream()
                            .filter(cluster -> cluster.type == pivot.type())
                            .filter(cluster -> Math.abs(cluster.midpoint() - pivot.price()) <= tolerance)
                            .min(Comparator.comparingDouble(cluster -> Math.abs(cluster.midpoint() - pivot.price())))
                            .orElse(null);
                    if (nearest == null) {
                        nearest = new ZoneCluster(pivot.type());
                        clusters.add(nearest);
                    }
                    nearest.pivots.add(pivot);
                });
        return clusters;
    }

    private SupportResistanceZone toZone(
            ZoneCluster cluster,
            List<PriceBar> bars,
            TechnicalIndicators indicators,
            double averageVolume,
            double atr,
            double currentPrice
    ) {
        double midpoint = cluster.midpoint();
        double halfWidth = Math.max(midpoint * MINIMUM_ZONE_PERCENT, atr * 0.35);
        double lower = midpoint - halfWidth;
        double upper = midpoint + halfWidth;
        Pivot first = cluster.pivots.getFirst();
        Pivot last = cluster.pivots.getLast();

        int touchScore = Math.min(30, cluster.pivots.size() * 8);
        double pivotVolume = cluster.pivots.stream().mapToDouble(Pivot::volume).average().orElse(0);
        double volumeRatio = averageVolume <= 0 ? 0 : pivotVolume / averageVolume;
        int volumeScore = clamp((int) Math.round((volumeRatio - 0.5) / 1.5 * 20), 0, 20);
        double bounceAtr = cluster.pivots.stream().mapToDouble(Pivot::bounceAtr).average().orElse(0);
        int bounceScore = clamp((int) Math.round(bounceAtr * 7), 0, 20);
        int barsSinceTouch = Math.max(0, bars.size() - 1 - last.index());
        int recencyScore = clamp((int) Math.round(15.0 * (1.0 - (double) barsSinceTouch / bars.size())), 0, 15);
        int confluenceScore = movingAverageConfluence(indicators, lower, upper, atr);
        ZoneScoreBreakdown breakdown = new ZoneScoreBreakdown(
                touchScore, volumeScore, bounceScore, recencyScore, confluenceScore);

        List<String> evidence = new ArrayList<>();
        evidence.add("확정 Pivot " + cluster.pivots.size() + "회");
        evidence.add(String.format("평균 거래량 %.2fx", volumeRatio));
        evidence.add(String.format("평균 반응 %.2f ATR", bounceAtr));
        if (near(indicators.ma120(), lower, upper, atr)) evidence.add("MA120 밀집");
        if (near(indicators.ma200(), lower, upper, atr)) evidence.add("MA200 밀집");

        return new SupportResistanceZone(
                cluster.type,
                decimal(lower),
                decimal(upper),
                decimal(midpoint),
                breakdown.total(),
                state(cluster.type, bars, lower, upper, midpoint, atr, last.index()),
                decimal(distancePercent(currentPrice, lower, upper)),
                cluster.pivots.size(),
                first.pivotTime(),
                last.confirmedAt(),
                last.pivotTime(),
                breakdown,
                List.copyOf(evidence),
                cluster.pivots.stream().map(Pivot::pivotTime).toList()
        );
    }

    private int movingAverageConfluence(TechnicalIndicators indicators, double lower, double upper, double atr) {
        int score = 0;
        if (near(indicators.ma120(), lower, upper, atr)) score += 8;
        if (near(indicators.ma200(), lower, upper, atr)) score += 7;
        return score;
    }

    private boolean near(BigDecimal average, double lower, double upper, double atr) {
        if (average == null) return false;
        double value = value(average);
        double margin = atr * 0.25;
        return value >= lower - margin && value <= upper + margin;
    }

    private ZoneState state(
            ZoneType type,
            List<PriceBar> bars,
            double lower,
            double upper,
            double midpoint,
            double atr,
            int lastTouchIndex
    ) {
        double latest = value(bars.getLast().close());
        double previous = bars.size() > 1 ? value(bars.get(bars.size() - 2).close()) : latest;
        boolean brokenNow = type == ZoneType.SUPPORT ? latest < lower : latest > upper;
        boolean brokenBefore = type == ZoneType.SUPPORT ? previous < lower : previous > upper;
        if (brokenNow && brokenBefore) return ZoneState.CONFIRMED;
        if (brokenNow) return ZoneState.BREAK;
        if (latest >= lower && latest <= upper) return ZoneState.TOUCH;
        boolean favorable = type == ZoneType.SUPPORT
                ? latest > midpoint + atr * 0.5
                : latest < midpoint - atr * 0.5;
        if (bars.size() - 1 - lastTouchIndex <= 5 && favorable) return ZoneState.BOUNCE;
        if (distancePercent(latest, lower, upper) <= 1.0) return ZoneState.APPROACH;
        return ZoneState.WATCH;
    }

    private double distancePercent(double currentPrice, double lower, double upper) {
        if (currentPrice >= lower && currentPrice <= upper) return 0;
        double distance = currentPrice < lower ? lower - currentPrice : currentPrice - upper;
        return Math.abs(distance / currentPrice * 100);
    }

    private double averageRange(List<PriceBar> bars) {
        return bars.stream()
                .mapToDouble(bar -> value(bar.high().subtract(bar.low())))
                .average()
                .orElse(0);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static double value(BigDecimal value) {
        return value.doubleValue();
    }

    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(value).setScale(8, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private record Pivot(
            ZoneType type,
            int index,
            double price,
            Instant pivotTime,
            Instant confirmedAt,
            double volume,
            double bounceAtr
    ) {
    }

    private static final class ZoneCluster {
        private final ZoneType type;
        private final List<Pivot> pivots = new ArrayList<>();

        private ZoneCluster(ZoneType type) {
            this.type = type;
        }

        private double midpoint() {
            return pivots.stream().mapToDouble(Pivot::price).average().orElse(0);
        }
    }
}
