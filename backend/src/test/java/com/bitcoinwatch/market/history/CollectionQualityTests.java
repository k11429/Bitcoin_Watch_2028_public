package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CollectionQualityTests {
    static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z"), FROM = NOW.minus(Duration.ofHours(24));
    CollectionQualityService.Run run(String provider, long ago, String status) { return new CollectionQualityService.Run(java.util.UUID.randomUUID().toString(), provider, NOW.minusSeconds(ago), NOW.minusSeconds(ago - 1), status); }
    CollectionQualityService.Report report(List<CollectionQualityService.Run> runs) { return CollectionQualityService.summarize(FROM, NOW, runs, Map.of()); }
    @Test void emptyWindowIsNoRecordsAndNotSuccessfulUptime() {
        var report = report(List.of());
        assertThat(report.version()).isEqualTo("collection-quality-v4"); assertThat(report.windowHours()).isEqualTo(24);
        assertThat(report.rows()).hasSize(8).allSatisfy(r -> { assertThat(r.recordedRuns()).isZero(); assertThat(r.lastRecordedStatus()).isEqualTo("NO_RECORDS"); assertThat(r.longestGap()).isNull(); assertThat(r.lastSuccessAt()).isNull(); });
        assertThat(report.notes()).anyMatch(n -> n.contains("가동률·전체 성공률을 뜻하지"));
        assertThat(report.notes()).anyMatch(n -> n.contains("정산 전 Funding"));
    }
    @Test void successesAndBothFailureCategoriesRemainSeparate() {
        var row = report(List.of(run("COINGECKO", 3600, "SUCCESS"), run("COINGECKO", 1800, "SOURCE_ERROR"), run("COINGECKO", 60, "STORAGE_ERROR"))).rows().get(2);
        assertThat(row.recordedRuns()).isEqualTo(3); assertThat(row.successes()).isEqualTo(1); assertThat(row.sourceFailures()).isEqualTo(1); assertThat(row.storageFailures()).isEqualTo(1);
        assertThat(row.lastRecordedStatus()).isEqualTo("STORAGE_ERROR"); assertThat(row.lastSuccessAt()).isEqualTo(NOW.minusSeconds(3599));
        assertThat(row.longestGap().seconds()).isEqualTo(1800); assertThat(row.firstAttemptAt()).isEqualTo(NOW.minusSeconds(3600));
    }
    @Test void longestGapUsesOnlyObservedNeighborsNotTwentyFourHourWindowEdges() {
        var a = run("BYBIT", 120, "SUCCESS"); var b = run("BYBIT", 60, "SUCCESS");
        var row = report(List.of(b, a, a)).rows().get(5);
        assertThat(row.recordedRuns()).isEqualTo(3); assertThat(row.longestGap().seconds()).isEqualTo(60);
        assertThat(report(List.of(a, a)).rows().get(5).longestGap()).isNull();
        assertThat(report(List.of(a, b)).rows().get(5).longestGap()).isEqualTo(row.longestGap());
    }
    @Test void sameTimeConflictingOutcomesDoNotArbitrarilyShowSuccess() {
        var row = report(List.of(run("FRED_VIX", 60, "SUCCESS"), run("FRED_VIX", 60, "SOURCE_ERROR"))).rows().getFirst();
        assertThat(row.lastRecordedStatus()).isEqualTo("MIXED"); assertThat(row.longestGap()).isNull();
    }
    @Test void nonDurableErrorIsSeparateFromHistoricalSuccesses() {
        var report = CollectionQualityService.summarize(FROM, NOW, List.of(run("COINGECKO", 60, "SUCCESS")), Map.of("COINGECKO", "STORAGE_ERROR"));
        assertThat(report.rows().get(2).runtimeStorageError()).isTrue(); assertThat(report.rows().get(2).storageFailures()).isZero();
        assertThat(report.rows().get(2).successes()).isEqualTo(1);
    }
    @Test void invalidOrOutOfWindowEvidenceIsNotAggregatedAsHealthy() {
        for (var bad : List.of(run("COMPOSITE_REGIME", 60, "SOURCE_ERROR"), run("BYBIT", 60, "UNKNOWN"), run("BYBIT", -60, "SUCCESS"),
                run("BYBIT", 86401, "SUCCESS"), new CollectionQualityService.Run(java.util.UUID.randomUUID().toString(), "BYBIT", NOW.minusSeconds(10), NOW.minusSeconds(20), "SUCCESS")))
            assertThatThrownBy(() -> report(List.of(bad))).isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
    }
    @Test void sevenDayWindowIsExplicitAndDoesNotChangeEvidenceRules() {
        var from = NOW.minus(Duration.ofDays(7));
        var run = new CollectionQualityService.Run(java.util.UUID.randomUUID().toString(), "COINGECKO",
                NOW.minus(Duration.ofDays(6)), NOW.minus(Duration.ofDays(6)).plusSeconds(1), "SUCCESS");
        var report = CollectionQualityService.summarize(from, NOW, 168, List.of(run), Map.of());
        assertThat(report.version()).isEqualTo("collection-quality-v4"); assertThat(report.windowHours()).isEqualTo(168);
        assertThat(report.from()).isEqualTo(from); assertThat(report.rows().get(2).successes()).isEqualTo(1);
        assertThatThrownBy(() -> CollectionQualityService.summarize(FROM, NOW, 168, List.of(), Map.of()))
                .isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
    }
}
