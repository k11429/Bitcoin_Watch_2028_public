package com.bitcoinwatch.market.history;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Change;
import com.bitcoinwatch.market.history.IndicatorDynamicsEngine.Point;

/** Point-in-time observations, not synthetic hourly candles or a reconstructed dominance history. */
public final class MarketStructureHistory {
    private MarketStructureHistory() { }
    public static final Duration TOLERANCE = Duration.ofMinutes(45);
    public static final List<Integer> QUERY_HOURS = IntStream.concat(IntStream.rangeClosed(1, 21), IntStream.of(24, 168, 720)).boxed().toList();
    public static final List<String> WINDOWS = List.of("1시간 전 대비", "4시간 전 대비", "24시간 전 대비", "7일 전 대비", "30일 전 대비");
    public static final List<Duration> DURATIONS = List.of(Duration.ofHours(1), Duration.ofHours(4), Duration.ofDays(1), Duration.ofDays(7), Duration.ofDays(30));
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'KST'").withZone(ZoneId.of("Asia/Seoul"));
    public static Point baseline(List<Point> points, Instant target) {
        return points.stream().filter(p -> !p.at().isAfter(target) && !p.at().isBefore(target.minus(TOLERANCE)))
                .max(Comparator.comparing(Point::at)).orElse(null);
    }
    public static boolean duplicateTimes(List<Point> points) { return points.stream().map(Point::at).distinct().count() != points.size(); }
    public static Change compare(IndicatorDynamicsEngine engine, String metric, String label, List<Point> input,
            String window, Duration duration, String quality) {
        if (!"READY".equals(quality)) return IndicatorDynamicsEngine.missing(window, "CURRENT_UNAVAILABLE", "현재 자료가 지연·미확인이어서 변화 비교를 보류해요.");
        if (input.isEmpty()) return IndicatorDynamicsEngine.missing(window, "ANCHOR_UNAVAILABLE", "화면의 현재값과 일치하는 저장 관측을 확인하지 못했어요.");
        if (duplicateTimes(input)) return IndicatorDynamicsEngine.missing(window, "DUPLICATE_HISTORY", "같은 시각의 관측이 중복되어 비교 기준을 확인해야 해요.");
        var sorted = input.stream().sorted(Comparator.comparing(Point::at)).toList();
        var current = sorted.getLast(); var target = current.at().minus(duration);
        var base = baseline(sorted, target);
        if (base == null) {
            String status = sorted.getFirst().at().isAfter(target) ? "WINDOW_NOT_COVERED" : "BASELINE_NOT_OBSERVED";
            return IndicatorDynamicsEngine.missing(window, status, "필요한 기준은 " + TIME.format(target) + " 이전45분 이내 관측이에요. 해당 관측은 없어요. "
                    + "현재 조회된 같은 기준 자료는 " + TIME.format(sorted.getFirst().at()) + "~" + TIME.format(current.at()) + "예요. "
                    + "현재값 수집 정상과 과거 비교 가능 여부는 별개이며, 수집 전/중단 중 과거값을 현재값으로 채우지 않아요.");
        }
        var result = engine.compare(metric, label, List.of(base, current), window, 1, Duration.ZERO, Duration.ZERO, Duration.ZERO, false, quality);
        return new Change(result.window(), result.status(), result.direction(), result.previous(), result.current(), result.difference(), result.differenceUnit(),
                result.changePercent(), result.from(), result.to(), result.samples(), 0, result.interpretation()
                + " 목표 시각 이전45분 이내의 실제 관측과 비교한 양끝 변화이며 중간 경로의 연속 추세는 아니에요.", result.evidenceIds());
    }
}
