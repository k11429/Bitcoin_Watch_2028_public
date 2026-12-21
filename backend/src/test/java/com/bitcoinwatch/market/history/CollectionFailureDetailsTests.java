package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CollectionFailureDetailsTests {
    static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");
    CollectionQualityService.Run run(int id, String collector, long startAgo, long endAgo, String status) {
        return new CollectionQualityService.Run("00000000-0000-0000-0000-%012d".formatted(id), collector, NOW.minusSeconds(startAgo), NOW.minusSeconds(endAgo), status);
    }
    CollectionQualityService.Row row(List<CollectionQualityService.Run> runs) {
        return CollectionQualityService.summarize(NOW.minusSeconds(86400), NOW, runs, Map.of()).rows().get(5);
    }
    @Test void noFailureIsAnEmptyRecordedListNotAnIncidentHealthClaim() {
        assertThat(row(List.of()).failureDetails()).isEqualTo(new CollectionQualityService.FailureDetails(0, 5, 0, List.of()));
        assertThat(row(List.of(run(1, "BYBIT", 60, 59, "SUCCESS"))).failureDetails().items()).isEmpty();
    }
    @Test void nextSuccessIsFromTheSameCollectorAfterCompletionAndUsesEarliestCompletion() {
        var failed = run(1, "BYBIT", 600, 580, "SOURCE_ERROR");
        var next = run(3, "BYBIT", 400, 390, "SUCCESS");
        var detail = row(List.of(failed, run(2, "BYBIT", 500, 300, "SUCCESS"), next,
                run(4, "BYBIT_FUNDING_QUOTE", 579, 578, "SUCCESS"))).failureDetails().items().getFirst();
        assertThat(detail.followingSuccess().id()).isEqualTo(next.id());
        assertThat(detail.followingSuccess().attemptedAt()).isEqualTo(next.attemptedAt());
        assertThat(detail.status()).isEqualTo("SOURCE_ERROR");
    }
    @Test void overlappingSameBoundaryAndConflictingSuccessesNeverMarkAFollowingSuccess() {
        var failed = run(1, "BYBIT", 600, 580, "STORAGE_ERROR");
        var detail = row(List.of(failed, run(2, "BYBIT", 590, 570, "SUCCESS"), run(3, "BYBIT", 580, 560, "SUCCESS"),
                run(4, "BYBIT", 400, 390, "SUCCESS"), run(5, "BYBIT", 400, 390, "SOURCE_ERROR")))
                .failureDetails().items().stream().filter(f -> f.id().equals(failed.id())).findFirst().orElseThrow();
        assertThat(detail.followingSuccess()).isNull();
    }
    @Test void recentFiveAreStableAndOlderFailuresRemainInTheTotal() {
        var runs = new ArrayList<CollectionQualityService.Run>();
        for (int i = 1; i <= 8; i++) runs.add(run(i, "BYBIT", i * 60, i * 60 - 1, "SOURCE_ERROR"));
        var detail = row(runs).failureDetails();
        assertThat(detail.total()).isEqualTo(8); assertThat(detail.omitted()).isEqualTo(3); assertThat(detail.items()).hasSize(5);
        assertThat(detail.items()).extracting(CollectionQualityService.Failure::id).containsExactlyElementsOf(runs.subList(0, 5).stream().map(CollectionQualityService.Run::id).toList());
        java.util.Collections.reverse(runs); assertThat(row(runs).failureDetails()).isEqualTo(detail);
        var tie = row(List.of(run(2, "BYBIT", 60, 59, "SOURCE_ERROR"), run(1, "BYBIT", 60, 59, "STORAGE_ERROR"))).failureDetails();
        assertThat(tie.items().getFirst().id()).endsWith("000000000001");
    }
    @Test void followingSuccessDoesNotEraseLaterFailureOrTheCurrentRuntimeError() {
        var runs = List.of(run(1, "BYBIT", 600, 590, "SOURCE_ERROR"), run(2, "BYBIT", 500, 490, "SUCCESS"), run(3, "BYBIT", 60, 59, "STORAGE_ERROR"));
        var row = CollectionQualityService.summarize(NOW.minusSeconds(86400), NOW, runs, Map.of("BYBIT", "STORAGE_ERROR")).rows().get(5);
        assertThat(row.runtimeStorageError()).isTrue(); assertThat(row.lastRecordedStatus()).isEqualTo("STORAGE_ERROR");
        assertThat(row.failureDetails().items().getFirst().followingSuccess()).isNull();
        assertThat(row.failureDetails().items().get(1).followingSuccess()).isNotNull();
        assertThat(row.sourceFailures()).isEqualTo(1); assertThat(row.storageFailures()).isEqualTo(1);
    }
    @Test void successiveFailuresShareALaterSuccessWithoutBeingMergedIntoAnIncident() {
        var row = row(List.of(run(1, "BYBIT", 600, 590, "SOURCE_ERROR"), run(2, "BYBIT", 500, 490, "SOURCE_ERROR"), run(3, "BYBIT", 60, 59, "SUCCESS")));
        assertThat(row.failureDetails().total()).isEqualTo(2);
        assertThat(row.failureDetails().items()).allSatisfy(f -> assertThat(f.followingSuccess().id()).endsWith("000000000003"));
    }
    @Test void microsecondOrderingIsNotCollapsedToTheSameMillisecond() {
        var base = NOW.minusSeconds(60);
        var failed = new CollectionQualityService.Run("00000000-0000-0000-0000-000000000001", "BYBIT", base, base.plusNanos(100_000), "SOURCE_ERROR");
        var succeeded = new CollectionQualityService.Run("00000000-0000-0000-0000-000000000002", "BYBIT", base.plusNanos(200_000), base.plusNanos(300_000), "SUCCESS");
        assertThat(row(List.of(failed, succeeded)).failureDetails().items().getFirst().followingSuccess().id()).isEqualTo(succeeded.id());
    }
}
