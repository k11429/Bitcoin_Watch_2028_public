package com.bitcoinwatch.market.history;

import com.bitcoinwatch.market.derivatives.FundingQuoteService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Recorded collection runs, not uptime, HTTP request counts, or market-data completeness. */
@Service
public class CollectionQualityService {
    static final int MAX_RUNS = 20_000;
    static final int MAX_RUNS_7D = 100_000;
    static final int FAILURE_LIMIT = 5;
    static final List<String> COLLECTORS = List.of("FRED_VIX", "FRED_YIELD", "COINGECKO", "COINMETRICS", "BINANCE_FUTURES", "BYBIT",
            "BINANCE_FUNDING_QUOTE", "BYBIT_FUNDING_QUOTE");
    static final Map<String, String> LABELS = Map.of("FRED_VIX", "VIX 공포지수", "FRED_YIELD", "미국 10년물 금리",
            "COINGECKO", "도미넌스·시장 규모", "COINMETRICS", "온체인 지표", "BINANCE_FUTURES", "Binance 정산 Funding·OI", "BYBIT", "Bybit 정산 Funding·OI",
            "BINANCE_FUNDING_QUOTE", "Binance 정산 전 Funding 예상치", "BYBIT_FUNDING_QUOTE", "Bybit 정산 전 Funding 예상치");
    private final JdbcTemplate jdbc;
    private final HistoryRecorder recorder;
    private final FundingQuoteService quotes;
    private final Clock clock;
    public CollectionQualityService(JdbcTemplate jdbc, HistoryRecorder recorder, FundingQuoteService quotes, Clock marketDataClock) {
        this.jdbc = jdbc; this.recorder = recorder; this.quotes = quotes; this.clock = marketDataClock;
    }
    record Run(String id, String collector, Instant attemptedAt, Instant completedAt, String status) { }
    private record OutcomeTime(Instant attemptedAt, Instant completedAt) { }
    public record FollowingSuccess(String id, Instant attemptedAt, Instant completedAt) { }
    public record Failure(String id, Instant attemptedAt, Instant completedAt, String status, FollowingSuccess followingSuccess) { }
    public record FailureDetails(int total, int limit, int omitted, List<Failure> items) { }
    public record Gap(Instant from, Instant to, long seconds) { }
    public record Row(String collector, String label, int recordedRuns, int successes, int sourceFailures, int storageFailures,
            Instant firstAttemptAt, Instant lastAttemptAt, Instant lastSuccessAt, String lastRecordedStatus, Gap longestGap,
            boolean runtimeStorageError, FailureDetails failureDetails) { }
    public record Report(String version, Instant from, Instant asOf, int windowHours, List<Row> rows, List<String> notes) { }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public Report report(int windowHours) {
        int maxRuns = maxRuns(windowHours);
        Instant asOf = clock.instant().truncatedTo(ChronoUnit.MICROS), from = asOf.minus(Duration.ofHours(windowHours));
        var runs = jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    SELECT id,collector,attempted_at,completed_at,status FROM (
                      SELECT id,collector,attempted_at,completed_at,status FROM market_collection_run
                      WHERE collector IN ('FRED_VIX','FRED_YIELD','COINGECKO','COINMETRICS','BINANCE_FUTURES','BYBIT')
                        AND attempted_at>=? AND attempted_at<? AND completed_at<=?
                      UNION ALL
                      SELECT id,CASE provider WHEN 'BINANCE_FUTURES' THEN 'BINANCE_FUNDING_QUOTE' ELSE 'BYBIT_FUNDING_QUOTE' END,
                             attempted_at,completed_at,status FROM funding_quote_run
                      WHERE provider IN ('BINANCE_FUTURES','BYBIT') AND attempted_at>=? AND attempted_at<? AND completed_at<=?
                    ) recorded
                    ORDER BY collector,attempted_at,completed_at,id
                    """);
            statement.setTimestamp(1, MarketHistoryStore.ts(from)); statement.setTimestamp(2, MarketHistoryStore.ts(asOf));
            statement.setTimestamp(3, MarketHistoryStore.ts(asOf)); statement.setTimestamp(4, MarketHistoryStore.ts(from));
            statement.setTimestamp(5, MarketHistoryStore.ts(asOf)); statement.setTimestamp(6, MarketHistoryStore.ts(asOf));
            statement.setMaxRows(maxRuns + 1); statement.setQueryTimeout(5); return statement;
        }, (r, i) -> new Run(r.getString(1), r.getString(2), r.getTimestamp(3).toInstant(), r.getTimestamp(4).toInstant(), r.getString(5)));
        if (runs.size() > maxRuns) throw new DataRetrievalFailureException("Collection quality range exceeds limit");
        var errors = new HashMap<>(recorder.storageErrors());
        quotes.storageErrors().forEach((provider, error) -> {
            if (provider.equals("BINANCE_FUTURES")) errors.put("BINANCE_FUNDING_QUOTE", error);
            else if (provider.equals("BYBIT")) errors.put("BYBIT_FUNDING_QUOTE", error);
        });
        return summarize(from, asOf, windowHours, runs, errors);
    }

    static Report summarize(Instant from, Instant asOf, List<Run> runs, Map<String, String> runtimeErrors) {
        return summarize(from, asOf, 24, runs, runtimeErrors);
    }

    static Report summarize(Instant from, Instant asOf, int windowHours, List<Run> runs, Map<String, String> runtimeErrors) {
        maxRuns(windowHours);
        if (!from.plus(Duration.ofHours(windowHours)).equals(asOf))
            throw new DataRetrievalFailureException("Invalid collection quality window");
        for (var run : runs) if (!COLLECTORS.contains(run.collector()) || run.attemptedAt().isBefore(from)
                || !run.attemptedAt().isBefore(asOf) || run.completedAt().isAfter(asOf) || run.completedAt().isBefore(run.attemptedAt())
                || !List.of("SUCCESS", "SOURCE_ERROR", "STORAGE_ERROR").contains(run.status()))
            throw new DataRetrievalFailureException("Invalid collection quality evidence");
        var rows = new ArrayList<Row>();
        for (String collector : COLLECTORS) {
            var records = runs.stream().filter(r -> r.collector().equals(collector)).toList();
            var times = records.stream().map(Run::attemptedAt).distinct().sorted().toList();
            Gap longest = null;
            for (int i = 1; i < times.size(); i++) {
                var gap = new Gap(times.get(i - 1), times.get(i), Duration.between(times.get(i - 1), times.get(i)).toSeconds());
                if (longest == null || Duration.between(gap.from(), gap.to()).compareTo(Duration.between(longest.from(), longest.to())) > 0) longest = gap;
            }
            int successes = (int) records.stream().filter(r -> r.status().equals("SUCCESS")).count();
            int sourceFailures = (int) records.stream().filter(r -> r.status().equals("SOURCE_ERROR")).count();
            int storageFailures = (int) records.stream().filter(r -> r.status().equals("STORAGE_ERROR")).count();
            var latest = records.stream().max(Comparator.comparing(Run::completedAt).thenComparing(Run::attemptedAt));
            // A same-time conflicting outcome is not arbitrarily presented as the latest success.
            String lastStatus = latest.map(last -> records.stream().filter(r -> r.completedAt().equals(last.completedAt())
                    && r.attemptedAt().equals(last.attemptedAt())).map(Run::status).distinct().count() > 1 ? "MIXED" : last.status()).orElse("NO_RECORDS");
            rows.add(new Row(collector, LABELS.get(collector), records.size(), successes, sourceFailures, storageFailures,
                    times.isEmpty() ? null : times.getFirst(), times.isEmpty() ? null : times.getLast(),
                    records.stream().filter(r -> r.status().equals("SUCCESS")).map(Run::completedAt).max(Instant::compareTo).orElse(null),
                    lastStatus, longest, runtimeErrors.containsKey(collector), failures(records)));
        }
        return new Report("collection-quality-v4", from, asOf, windowHours, List.copyOf(rows), List.of(
                "DB에 저장된 실행 기록만 집계해요. 서버·DB 중단 중 저장하지 못한 시도는 포함되지 않아 가동률·전체 성공률을 뜻하지 않아요.",
                "수집 성공은 저장 완료이며 최신성·비교 이력·Funding 주기 검증까지 정상이라는 뜻은 아니에요. 기동·수동·재조회 기록이 섞일 수 있어요.",
                "최대 간격은 집계 안의 서로 다른 시도 시각 사이예요. 첫/마지막 경계 바깥은 포함하지 않고, 긴 간격의 원인을 서버 중단으로 단정하지 않아요.",
                "정산 전 Funding 예상치는 정산 Funding·OI와 별도 수집이에요. 예상치 실행 이력은 이 기능 적용 후부터 기록하며, 이전 시도나 중단 구간은 복원하지 않아요.",
                "캔들·공용 판단 발행은 이 집계에 포함하지 않아요. 수집 기록 수는 새 예상치 개수나 실제 Funding 정산 횟수가 아니에요.",
                "실패 상세는 항목별 최근 5개예요. 이후 성공은 실패 완료 뒤 새로 시작한 같은 수집기의 저장 성공이며, 지표 정상화·장애 해소를 보장하지 않아요."));
    }

    private static int maxRuns(int windowHours) {
        return switch (windowHours) {
            case 24 -> MAX_RUNS;
            case 168 -> MAX_RUNS_7D;
            default -> throw new IllegalArgumentException("Only 24-hour and 7-day collection quality windows are supported");
        };
    }

    private static FailureDetails failures(List<Run> records) {
        var failed = records.stream().filter(r -> !r.status().equals("SUCCESS"))
                .sorted(Comparator.comparing(Run::completedAt).reversed().thenComparing(Run::attemptedAt, Comparator.reverseOrder())
                        .thenComparing(Run::id)).toList();
        var failedTimes = failed.stream().map(r -> new OutcomeTime(r.attemptedAt(), r.completedAt())).collect(Collectors.toSet());
        // Overlapping requests and same-time conflicting outcomes are not proof of a later successful attempt.
        var succeeded = records.stream().filter(r -> r.status().equals("SUCCESS"))
                .filter(r -> !failedTimes.contains(new OutcomeTime(r.attemptedAt(), r.completedAt())))
                .sorted(Comparator.comparing(Run::completedAt).thenComparing(Run::attemptedAt).thenComparing(Run::id)).toList();
        var items = failed.stream().limit(FAILURE_LIMIT).map(f -> {
            var next = succeeded.stream().filter(s -> s.attemptedAt().isAfter(f.completedAt())).findFirst()
                    .map(s -> new FollowingSuccess(s.id(), s.attemptedAt(), s.completedAt())).orElse(null);
            return new Failure(f.id(), f.attemptedAt(), f.completedAt(), f.status(), next);
        }).toList();
        return new FailureDetails(failed.size(), FAILURE_LIMIT, failed.size() - items.size(), items);
    }
}
