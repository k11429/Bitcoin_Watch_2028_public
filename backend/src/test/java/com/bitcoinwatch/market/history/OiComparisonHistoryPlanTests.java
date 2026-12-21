package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OiComparisonHistoryPlanTests {
    private final Instant now = Instant.parse("2026-09-10T03:17:39Z");
    private Set<Instant> fullGrid() {
        var result = new HashSet<Instant>();
        for (Instant at = OiComparisonHistoryPlan.from(now); at.isBefore(HistoryRecoveryPlan.target("BYBIT", now)); at = at.plusSeconds(300)) result.add(at);
        return result;
    }
    @Test void emptyHistoryCoversAtLeastEightDaysWithBoundedEightHourPages() {
        var pages = OiComparisonHistoryPlan.missing(now, Set.of(), List.of());
        assertThat(pages.getFirst().from()).isBeforeOrEqualTo(now.minus(Duration.ofDays(8)));
        assertThat(pages.getLast().to()).isEqualTo(HistoryRecoveryPlan.target("BYBIT", now));
        assertThat(pages).allSatisfy(p -> assertThat(Duration.between(p.from(), p.to())).isLessThanOrEqualTo(Duration.ofHours(8)));
        for (int i = 1; i < pages.size(); i++) assertThat(pages.get(i).from()).isEqualTo(pages.get(i - 1).to());
    }
    @Test void completeHistoryOverFiveHundredObservationsIsNotBackfilledAgain() {
        var grid = fullGrid(); assertThat(grid.size()).isGreaterThan(2300);
        assertThat(OiComparisonHistoryPlan.missing(now, grid, List.of())).isEmpty();
    }
    @Test void interiorHoleIsFoundEvenWhenBothEndpointsExist() {
        var grid = fullGrid(); var hole = OiComparisonHistoryPlan.from(now).plusSeconds(900); grid.remove(hole);
        assertThat(OiComparisonHistoryPlan.missing(now, grid, List.of()))
                .containsExactly(new OiComparisonHistoryPlan.Range(hole, hole.plusSeconds(300)));
    }
    @Test void retainedRetryRangesAreExcludedAndNeverOverlapped() {
        var start = OiComparisonHistoryPlan.from(now);
        var pending = new OiComparisonHistoryPlan.Range(start.plusSeconds(300), start.plusSeconds(900));
        var pages = OiComparisonHistoryPlan.missing(now, Set.of(), List.of(pending));
        assertThat(pages.getFirst()).isEqualTo(new OiComparisonHistoryPlan.Range(start, start.plusSeconds(300)));
        assertThat(pages.get(1).from()).isEqualTo(pending.to());
        assertThat(pages).noneMatch(p -> p.from().isBefore(pending.to()) && p.to().isAfter(pending.from()));
    }
    @Test void manyIsolatedHolesAreQueuedInBoundedBatches() {
        var grid = fullGrid();
        for (Instant at = OiComparisonHistoryPlan.from(now); at.isBefore(HistoryRecoveryPlan.target("BYBIT", now)); at = at.plusSeconds(600)) grid.remove(at);
        var first = OiComparisonHistoryPlan.missing(now, grid, List.of());
        assertThat(first).hasSize(32);
        var next = OiComparisonHistoryPlan.missing(now, grid, first);
        assertThat(next).hasSize(32).doesNotContainAnyElementsOf(first);
    }
}
