package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;

class FundingHistoryRecoveryTests {
    private final Instant at = Instant.parse("2026-09-09T09:00:00Z");
    private final MutableClock clock = new MutableClock(at);
    private final DerivativesClient client = mock(DerivativesClient.class);
    private final FundingHistoryRecovery recovery = new FundingHistoryRecovery(client, clock);
    private Point point(Instant time) { return new Point(time, new BigDecimal("0.0004")); }
    private List<Point> history() {
        var result = new ArrayList<Point>();
        for (int i = 24; i >= 0; i--) result.add(point(at.minusSeconds(3600 + i * 28_800L)));
        return List.copyOf(result);
    }
    private DerivativesSnapshot snapshot(List<Point> funding) {
        return new DerivativesSnapshot("BYBIT", clock.instant(), "https://api.bybit.com", funding,
                List.of(new Point(at.minusSeconds(300), BigDecimal.TEN)),
                List.of(new Point(at.minusSeconds(300), new BigDecimal("100000"))), "BTC",
                List.of(FundingSchedule.observed("BYBIT", 480, "official", clock.instant())), "READY");
    }
    private FundingHistoryRecovery.Status status(DerivativesSnapshot value) {
        return recovery.status("BYBIT", new DerivativesEngine.Observation(true, value, clock.instant(), null), clock.instant());
    }
    private DerivativesSnapshot repair(DerivativesSnapshot fresh, DerivativesSnapshot previous) throws InterruptedException {
        recovery.recover(recovery.mergeKnown(fresh, previous));
        return recovery.mergeKnown(fresh, previous);
    }

    @Test void startupBackfillsEightDaysWithoutBackdatingCurrentScheduleOrReplacingPriceOi() throws Exception {
        var fresh = snapshot(List.of(point(at.minusSeconds(3600))));
        var fetched = history().stream().filter(p -> !p.at().isBefore(at.minus(Duration.ofDays(8)))).toList();
        when(client.fetchFundingHistory("BYBIT", at.minus(Duration.ofDays(8)), at)).thenReturn(fetched);
        var repaired = repair(fresh, null);
        assertThat(repaired.funding()).hasSize(fetched.size());
        assertThat(repaired.openInterestBtc()).isEqualTo(fresh.openInterestBtc());
        assertThat(repaired.pricesUsdt()).isEqualTo(fresh.pricesUsdt());
        assertThat(repaired.fundingSchedules()).isEqualTo(fresh.fundingSchedules());
        assertThat(status(repaired).state()).isEqualTo("FETCHED");
        assertThat(status(repaired).observedFrom()).isEqualTo(at);
        assertThat(status(repaired).fundingQuality()).isEqualTo("UNVERIFIED_INTERVAL");
        assertThat(status(repaired).fundingReason()).contains("정산값은", "주기 적용 기록이 부족");
    }

    @Test void retrievingMissingSettlementRepairsAnActuallyVerifiedGap() throws Exception {
        var latest = at.minusSeconds(3600);
        var earlier = latest.minusSeconds(57_600);
        var fresh = new DerivativesSnapshot("BYBIT", at, "https://api.bybit.com",
                List.of(point(earlier), point(latest)), List.of(), List.of(), "BTC",
                List.of(new FundingSchedule("BYBIT", "BTCUSDT", 480, "official-effective-range", at, at, earlier, latest)), "READY");
        assertThat(new FundingIntervalPolicy().evaluate(fresh, at).status()).isEqualTo("GAPPED_SETTLEMENTS");
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of(point(earlier), point(latest.minusSeconds(28_800)), point(latest)));
        var repaired = repair(fresh, null);
        assertThat(status(repaired).fundingQuality()).isEqualTo("READY");
        assertThat(new FundingIntervalPolicy().evaluate(repaired, at).normalized8hPercent()).isEqualByComparingTo("0.04");
    }

    @Test void enoughSettlementsDoNotCauseRepeatedBackfillsWhileMetadataIsStillUnverified() throws Exception {
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of());
        var first = repair(snapshot(history()), null);
        clock.now = at.plus(Duration.ofMinutes(20));
        var next = repair(snapshot(history()), first);
        assertThat(status(next).fundingQuality()).isEqualTo("UNVERIFIED_INTERVAL");
        verify(client, times(1)).fetchFundingHistory(any(), any(), any());
    }

    @Test void failedBackfillKeepsLiveDataAndRetriesOnlyAfterTheDelay() throws Exception {
        when(client.fetchFundingHistory(any(), any(), any())).thenThrow(new IOException("private response body"));
        var fresh = snapshot(history());
        var first = repair(fresh, null);
        assertThat(first.funding()).isEqualTo(fresh.funding());
        assertThat(first.pricesUsdt()).isEqualTo(fresh.pricesUsdt());
        assertThat(status(first).state()).isEqualTo("RETRY_WAIT");
        assertThat(status(first).nextRetryAt()).isEqualTo(at.plusSeconds(120));
        assertThat(status(first).message()).doesNotContain("private response body");
        clock.now = at.plusSeconds(119);
        repair(snapshot(history()), first);
        verify(client, times(1)).fetchFundingHistory(any(), any(), any());
        clock.now = at.plusSeconds(120);
        repair(snapshot(history()), first);
        verify(client, times(2)).fetchFundingHistory(any(), any(), any());
        assertThat(status(first).nextRetryAt()).isEqualTo(at.plusSeconds(360));
    }

    @Test void emptyResponsesStayInsufficientAndAreRetriedAfterFifteenMinutes() throws Exception {
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of());
        var fresh = snapshot(List.of());
        repair(fresh, null);
        assertThat(status(fresh).fundingQuality()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(status(fresh).fetchedCount()).isZero();
        clock.now = at.plusSeconds(899);
        repair(snapshot(List.of()), null);
        verify(client, times(1)).fetchFundingHistory(any(), any(), any());
        clock.now = at.plusSeconds(900);
        repair(snapshot(List.of()), null);
        verify(client, times(2)).fetchFundingHistory(any(), any(), any());
    }

    @Test void previousFundingIsRetainedAndFreshResponseWinsOlderRecoveryCorrectionsWithoutMutatingSnapshots() throws Exception {
        var fresh = snapshot(List.of(point(at.minusSeconds(3600))));
        var previous = snapshot(List.of(point(at.minusSeconds(32_400)), point(at.minusSeconds(3600))));
        var corrected = new Point(at.minusSeconds(3600), new BigDecimal("-0.0008"));
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of(corrected));
        var repaired = repair(fresh, previous);
        assertThat(repaired.funding()).containsExactly(point(at.minusSeconds(32_400)), point(at.minusSeconds(3600)));
        assertThat(fresh.funding()).containsExactly(point(at.minusSeconds(3600)));
        assertThat(previous.funding().getLast().value()).isEqualByComparingTo("0.0004");
    }

    @Test void previousOtherSourceAndFutureReceiptCannotSupplyMissingHistory() throws Exception {
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of());
        var base = snapshot(history());
        for (var old : List.of(new DerivativesSnapshot("BYBIT", at, "another-source", base.funding(), List.of(), List.of(), "BTC"),
                new DerivativesSnapshot("BYBIT", at.plusSeconds(1), base.source(), base.funding(), List.of(), List.of(), "BTC"))) {
            var repaired = repair(snapshot(List.of(point(at.minusSeconds(3600)))), old);
            assertThat(repaired.funding()).hasSize(1);
        }
    }

    @Test void invalidRecoveryAndDuplicateConflictsAreNotMarkedAsFetched() throws Exception {
        var fresh = snapshot(List.of(point(at.minusSeconds(3600))));
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of(point(at.plusSeconds(1))));
        var repaired = repair(fresh, null);
        assertThat(repaired.funding()).isEqualTo(fresh.funding());
        assertThat(status(repaired).state()).isEqualTo("RETRY_WAIT");
    }

    @Test void statusIsReadOnlyAndDisabledAndErrorsCannotBecomeReady() {
        var fresh = snapshot(history());
        assertThat(recovery.status("BYBIT", new DerivativesEngine.Observation(false, fresh, at, null), at).state()).isEqualTo("DISABLED");
        assertThat(recovery.status("BYBIT", new DerivativesEngine.Observation(true, fresh, at, "storage failed"), at).fundingQuality()).isEqualTo("ERROR");
        assertThat(status(fresh).state()).isEqualTo("PENDING");
        verifyNoInteractions(client);
    }

    @Test void completedRecoveryCannotChangeAnEarlierLiveReceiptOrLeakFutureReceivedHistory() throws Exception {
        var fresh = snapshot(List.of(point(at.minusSeconds(3600))));
        var extra = point(at.minusSeconds(32_400));
        when(client.fetchFundingHistory(any(), any(), any())).thenAnswer(invocation -> {
            clock.now = at.plusSeconds(120);
            return List.of(extra);
        });
        recovery.recover(fresh);

        var earlier = recovery.mergeKnown(fresh, null);
        assertThat(earlier.receivedAt()).isEqualTo(at);
        assertThat(earlier.funding()).isEqualTo(fresh.funding());
        var later = snapshot(fresh.funding());
        var merged = recovery.mergeKnown(later, fresh);
        assertThat(merged.receivedAt()).isEqualTo(later.receivedAt());
        assertThat(merged.funding()).containsExactly(extra, fresh.funding().getFirst());
        assertThat(merged.fundingSchedules()).isEqualTo(later.fundingSchedules());
        assertThat(merged.openInterestBtc()).isEqualTo(later.openInterestBtc());
        assertThat(merged.pricesUsdt()).isEqualTo(later.pricesUsdt());
    }

    @Test void recoveryCacheCannotCrossSourceOrOverrideNewerLiveCorrections() throws Exception {
        var extra = point(at.minusSeconds(32_400));
        when(client.fetchFundingHistory(any(), any(), any())).thenReturn(List.of(extra));
        recovery.recover(snapshot(List.of()));
        clock.now = at.plusSeconds(1);
        var correction = new Point(extra.at(), new BigDecimal("-0.0008"));
        assertThat(recovery.mergeKnown(snapshot(List.of(correction)), null).funding()).containsExactly(correction);
        var other = new DerivativesSnapshot("BYBIT", clock.instant(), "another-source", List.of(), List.of(), List.of(), "BTC");
        assertThat(recovery.mergeKnown(other, null).funding()).isEmpty();
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        private MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
