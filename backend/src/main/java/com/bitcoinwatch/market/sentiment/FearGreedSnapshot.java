package com.bitcoinwatch.market.sentiment;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Provider dates are not proven original publication timestamps. */
public record FearGreedSnapshot(Instant receivedAt, List<Point> points) {
    public static final String PROVIDER = "ALTERNATIVE_ME";
    public static final String SOURCE = "https://alternative.me/crypto/fear-and-greed-index/";
    public static final Set<String> CLASSIFICATIONS = Set.of("Extreme Fear", "Fear", "Neutral", "Greed", "Extreme Greed");
    public record Point(Instant at, int value, String classification) { }
    public FearGreedSnapshot {
        if (receivedAt == null || points == null || points.isEmpty() || points.size() > 366)
            throw new IllegalArgumentException("Invalid sentiment snapshot");
        var dates = new HashSet<java.time.LocalDate>();
        for (var p : points) {
            if (p == null || p.at() == null || p.at().isBefore(Instant.parse("2018-01-01T00:00:00Z"))
                    || p.at().isAfter(receivedAt) || p.value() < 0 || p.value() > 100
                    || !CLASSIFICATIONS.contains(p.classification()) || !dates.add(p.at().atZone(ZoneOffset.UTC).toLocalDate()))
                throw new IllegalArgumentException("Invalid or duplicate daily sentiment point");
        }
        points = points.stream().sorted(Comparator.comparing(Point::at)).toList();
    }
}
