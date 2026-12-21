package com.bitcoinwatch.market.sentiment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import com.bitcoinwatch.market.sentiment.FearGreedSnapshot.Point;

public final class FearGreedEngine {
    private FearGreedEngine() { }
    public record Change(int days, String status, Instant baselineAt, Integer baselineValue, Integer points) { }
    public record Report(String version, Instant asOf, String status, String provider, String source, String market,
            boolean includedInRegime, boolean historicalReplayEligible, Point latest, Instant receivedAt,
            Instant lastAttemptAt, Instant nextAttemptAt, String error, int availableDays, Instant historyFrom,
            List<Change> changes, BigDecimal average7d, BigDecimal average30d, List<Point> history) { }
    public static Report analyze(boolean enabled, FearGreedSnapshot snapshot, Instant attemptedAt,
            Instant nextAttemptAt, String error, Instant now) {
        boolean future = snapshot != null && snapshot.receivedAt().isAfter(now);
        var points = snapshot == null || future ? List.<Point>of() : snapshot.points();
        Point latest = points.isEmpty() ? null : points.getLast();
        String status = !enabled ? "DISABLED" : error != null || future ? "ERROR" : latest == null ? "WAITING"
                : latest.at().plus(Duration.ofHours(48)).isBefore(now)
                    || snapshot.receivedAt().plus(Duration.ofHours(12)).isBefore(now) ? "STALE" : "READY";
        var byDate = points.stream().collect(Collectors.toMap(p -> date(p.at()), p -> p));
        var changes = IntStream.of(1, 7, 30).mapToObj(days -> {
            if (!status.equals("READY")) return new Change(days, status, null, null, null);
            Point baseline = byDate.get(date(latest.at()).minusDays(days));
            return baseline == null ? new Change(days, "MISSING_BASELINE", null, null, null)
                    : new Change(days, "READY", baseline.at(), baseline.value(), latest.value() - baseline.value());
        }).toList();
        return new Report("crypto-sentiment-v1", now, status, FearGreedSnapshot.PROVIDER, FearGreedSnapshot.SOURCE,
                "BTC", false, false, latest, snapshot == null ? null : snapshot.receivedAt(), attemptedAt,
                nextAttemptAt, future ? "저장 자료의 수신 시각 확인 필요" : error, points.size(),
                points.isEmpty() ? null : points.getFirst().at(), changes,
                status.equals("READY") ? average(byDate, latest, 7) : null,
                status.equals("READY") ? average(byDate, latest, 30) : null,
                latest == null ? List.of() : points.stream().filter(p -> !date(p.at()).isBefore(date(latest.at()).minusDays(30))).toList());
    }
    private static BigDecimal average(Map<LocalDate, Point> points, Point latest, int days) {
        int sum = 0;
        for (int d = 0; d < days; d++) {
            var point = points.get(date(latest.at()).minusDays(d));
            if (point == null) return null;
            sum += point.value();
        }
        return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(days), 2, RoundingMode.HALF_UP);
    }
    private static LocalDate date(Instant at) { return at.atZone(ZoneOffset.UTC).toLocalDate(); }
}
