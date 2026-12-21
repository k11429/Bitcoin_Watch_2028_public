package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;

class FundingIntervalPolicyTests {
    private final FundingIntervalPolicy policy = new FundingIntervalPolicy();
    private final Instant at = Instant.parse("2026-09-09T08:00:00Z");
    private Point point(Instant time) { return new Point(time, new BigDecimal("0.0004")); }
    private FundingSchedule range(int hours, Instant from, Instant until) {
        return new FundingSchedule("BYBIT", "BTCUSDT", hours * 60, "official-schedule", at, at, from, until);
    }
    private DerivativesSnapshot snapshot(List<Point> points, List<FundingSchedule> schedules, String status) {
        return new DerivativesSnapshot("BYBIT", at, "test", points, List.of(), List.of(), "BTC", schedules, status);
    }
    @Test void verifiedOneFourEightHourIntervalsUseMetadataNotRoundedGaps() {
        for (int hours : new int[]{1,4,8}) {
            var from = at.minus(Duration.ofHours(hours));
            var result = policy.evaluate(snapshot(List.of(point(from), point(at)), List.of(range(hours, from, at)), "READY"), at);
            assertThat(result.status()).isEqualTo("READY");
            assertThat(result.intervalHours()).isEqualByComparingTo(String.valueOf(hours));
            assertThat(result.normalized8hPercent()).isEqualByComparingTo(new BigDecimal("0.32").divide(BigDecimal.valueOf(hours)));
        }
    }
    @Test void oneOrTwoMissingEightHourSettlementsNeverHalveOrThirdTheRawRate() {
        for (int gapHours : new int[]{16,24}) {
            Instant from = at.minus(Duration.ofHours(gapHours));
            var result = policy.evaluate(snapshot(List.of(point(from), point(at)), List.of(range(8, from, at)), "READY"), at);
            assertThat(result.status()).isEqualTo("GAPPED_SETTLEMENTS");
            assertThat(result.normalized8hPercent()).isNull();
        }
    }
    @Test void currentMetadataIsNeverAppliedToEarlierSettlements() {
        var points = List.of(point(at.minusSeconds(28800)), point(at));
        assertThat(policy.evaluate(snapshot(points, List.of(FundingSchedule.observed("BYBIT",480,"official",at)), "READY"),at).status())
                .isEqualTo("UNVERIFIED_INTERVAL");
        assertThat(policy.evaluate(snapshot(points, List.of(), "UNAVAILABLE"), at).status()).isEqualTo("METADATA_UNAVAILABLE");
    }
    @Test void freshContinuousMetadataPollsEstablishCoverageButFailuresAndOutagesBreakIt() {
        Instant start = at.minusSeconds(28800);
        DerivativesSnapshot accumulated = null;
        for (Instant now = start; !now.isAfter(at); now = now.plusSeconds(60)) {
            var fresh = new DerivativesSnapshot("BYBIT",now,"test",List.of(point(start),point(at)),List.of(),List.of(),"BTC",
                    List.of(FundingSchedule.observed("BYBIT",480,"official",now)),"READY");
            accumulated = FundingIntervalPolicy.mergeObservedSchedules(accumulated,fresh);
        }
        assertThat(accumulated.fundingSchedules()).hasSize(1);
        assertThat(policy.evaluate(accumulated,at).status()).isEqualTo("READY");
        var failed = snapshot(accumulated.funding(),List.of(),"UNAVAILABLE");
        assertThat(policy.evaluate(FundingIntervalPolicy.mergeObservedSchedules(accumulated,failed),at).status()).isEqualTo("METADATA_UNAVAILABLE");
        var restarted = FundingIntervalPolicy.mergeObservedSchedules(accumulated,new DerivativesSnapshot("BYBIT",at.plusSeconds(240),"test",
                accumulated.funding(),List.of(),List.of(),"BTC",List.of(FundingSchedule.observed("BYBIT",480,"official",at.plusSeconds(240))),"READY"));
        assertThat(restarted.fundingSchedules()).hasSize(2);
    }
    @Test void realIntervalChangeRequiresKnownEffectiveRanges() {
        Instant start = at.minusSeconds(43200), changed = at.minusSeconds(14400);
        var schedules = List.of(range(8,start,changed),range(4,changed,at));
        assertThat(policy.evaluatePair("BYBIT",point(start),point(changed),schedules,at).intervalHours()).isEqualByComparingTo("8");
        assertThat(policy.evaluatePair("BYBIT",point(changed),point(at),schedules,at).intervalHours()).isEqualByComparingTo("4");
        assertThat(policy.evaluatePair("BYBIT",point(start),point(at),schedules,at).status()).isEqualTo("UNVERIFIED_INTERVAL");
    }
    @Test void millisecondsOrderAndExactDuplicatesDoNotAlterNormalizationButConflictsDo() {
        var earlier = point(at.minusSeconds(28800).plusMillis(4));
        var snapshot = snapshot(List.of(point(at),earlier,earlier), List.of(range(8,at.minusSeconds(28800),at)),"READY");
        assertThat(policy.evaluate(snapshot,at).normalized8hPercent()).isEqualByComparingTo("0.04");
        var conflict = new ArrayList<>(snapshot.funding()); conflict.add(new Point(at,BigDecimal.ONE));
        assertThat(policy.evaluate(snapshot(conflict,snapshot.fundingSchedules(),"READY"),at).status()).isEqualTo("INVALID_HISTORY");
    }
    @Test void staleFutureAndLegacyMetadataNeverProduceReadyWarnings() {
        var points = List.of(point(at.minusSeconds(28800)),point(at));
        var stale = new FundingSchedule("BYBIT","BTCUSDT",480,"official",at.minusSeconds(181),at.minusSeconds(28800),at.minusSeconds(28800),at);
        assertThat(policy.evaluate(snapshot(points,List.of(stale),"READY"),at).status()).isEqualTo("METADATA_STALE");
        var future = new FundingSchedule("BYBIT","BTCUSDT",480,"official",at.plusSeconds(1),at,at.minusSeconds(28800),at);
        assertThat(policy.evaluate(snapshot(points,List.of(future),"READY"),at).status()).isEqualTo("FUTURE_METADATA");
        var json = new ObjectMapper();
        var legacy = json.readValue("{\"provider\":\"BYBIT\",\"receivedAt\":\"2026-09-09T08:00:00Z\",\"source\":\"test\",\"funding\":[],\"openInterestBtc\":[],\"pricesUsdt\":[],\"openInterestBasis\":\"BTC\"}",DerivativesSnapshot.class);
        assertThat(legacy.fundingSchedules()).isEmpty();
        assertThat(policy.evaluate(legacy,at).status()).isEqualTo("METADATA_UNAVAILABLE");
    }
    @Test void partiallyOverlappingChangedScheduleCannotBeHiddenByABroadOldRange() {
        Instant from = at.minusSeconds(28800);
        var schedules = List.of(range(8,from,at),range(4,at.minusSeconds(14400),at));
        assertThat(policy.evaluate(snapshot(List.of(point(from),point(at)),schedules,"READY"),at).status()).isEqualTo("UNVERIFIED_INTERVAL");
        var reversed = new ArrayList<>(schedules); java.util.Collections.reverse(reversed);
        assertThat(policy.evaluate(snapshot(List.of(point(from),point(at)),reversed,"READY"),at).status()).isEqualTo("UNVERIFIED_INTERVAL");
    }
    @Test void aSettlementAfterTheSnapshotsReceiptCannotEnterCurrentNormalization() {
        var result = policy.evaluate(snapshot(List.of(point(at.minusSeconds(28800)),point(at),point(at.plusSeconds(60))),
                List.of(range(8,at.minusSeconds(28800),at.plusSeconds(60))),"READY"),at.plusSeconds(120));
        assertThat(result.fundingAt()).isEqualTo(at);
        assertThat(result.normalized8hPercent()).isEqualByComparingTo("0.04");
    }
    @Test void failedCollectionOrStorageBreaksContinuityEvenWithinFreshnessWindowWithoutDiscardingHistory() {
        var previous = snapshot(List.of(point(at.minusSeconds(28800)),point(at)),
                List.of(new FundingSchedule("BYBIT","BTCUSDT",480,"official",at,at.minusSeconds(28800),null,null)),"READY");
        var fresh = new DerivativesSnapshot("BYBIT",at.plusSeconds(60),"test",previous.funding(),List.of(),List.of(),"BTC",
                List.of(FundingSchedule.observed("BYBIT",480,"official",at.plusSeconds(60))),"READY");
        var recovered = FundingIntervalPolicy.mergeObservedSchedules(previous,fresh,false);
        assertThat(recovered.fundingSchedules()).hasSize(2);
        assertThat(recovered.fundingSchedules().getFirst()).isEqualTo(previous.fundingSchedules().getFirst());
        assertThat(recovered.fundingSchedules().getLast().observedFrom()).isEqualTo(fresh.receivedAt());
        var crossing = policy.evaluatePair("BYBIT",point(at.minusSeconds(60)),point(at.plusSeconds(28740)),recovered.fundingSchedules(),at.plusSeconds(28800));
        assertThat(crossing.status()).isEqualTo("UNVERIFIED_INTERVAL");
    }
}
