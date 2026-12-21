package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.history.HistoryRecorder;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class DerivativesFundingWorkerTests {
    private static final Instant AT = Instant.parse("2026-09-09T08:00:00Z");
    private final MutableClock clock = new MutableClock(AT);
    private final DerivativesClient client = mock(DerivativesClient.class);
    private final HistoryRecorder history = mock(HistoryRecorder.class);
    private final FundingHistoryRecovery recovery = spy(new FundingHistoryRecovery(client, clock));
    private DerivativesService service;

    private DerivativesService service(Duration staleAfter) throws Exception {
        var properties = new DerivativesProperties(true, false, true, Duration.ofMinutes(1), staleAfter,
                Duration.ofSeconds(8), URI.create("https://fapi.binance.com"), URI.create("https://api.bybit.com"));
        var market = new MarketDataProperties(true, null, null, null, null, null, null, null);
        when(history.restore("BYBIT", DerivativesSnapshot.class)).thenReturn(Optional.empty());
        when(client.fetch("BYBIT")).thenAnswer(invocation -> snapshot(clock.instant()));
        service = new DerivativesService(client, new DerivativesEngine(), properties, clock, market, history, recovery);
        return service;
    }

    private DerivativesSnapshot.Point point(Instant at, String value) {
        return new DerivativesSnapshot.Point(at, new BigDecimal(value));
    }
    private DerivativesSnapshot snapshot(Instant received) {
        return new DerivativesSnapshot("BYBIT", received, "https://api.bybit.com", List.of(point(AT, "0.0001")),
                List.of(point(AT.minusSeconds(3600), "100"), point(AT, "105")),
                List.of(point(AT.minusSeconds(3600), "100000"), point(AT, "101000")), "BTC",
                List.of(new FundingSchedule("BYBIT", "BTCUSDT", 480, "official", received, received,
                        AT.minusSeconds(28_800), AT)), "READY");
    }
    private DerivativesSnapshot published() { return service.captureAt(clock.instant()).snapshots().get("BYBIT"); }
    @AfterEach void stop() { if (service != null) service.stop(); }

    @Test void slowBackfillDoesNotDelayLivePublicationOrNextRefreshAndStopInterruptsTheWorker() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        when(client.fetchFundingHistory(any(), any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            try { release.await(); }
            catch (InterruptedException stopped) { interrupted.countDown(); throw stopped; }
            return List.of();
        });
        service(Duration.ofMinutes(3)).start();
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(published()).isNotNull();
            verify(history).derivatives(any(), eq(AT));
            service.refresh("BYBIT");
            verify(client, times(2)).fetch("BYBIT");
            verify(history, times(2)).derivatives(any(), eq(AT));
            verify(client, times(1)).fetchFundingHistory(any(), any(), any());
            assertThat(service.context().providers().stream().filter(p -> p.provider().equals("BYBIT")).findFirst().orElseThrow()
                    .priceOiQuality()).isEqualTo("READY");
            service.stop();
            assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
        } finally { release.countDown(); }
    }

    @Test void completedBackfillIsVisibleOnlyThroughTheNextLiveCommitWithItsOriginalReceipt() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var completed = new CountDownLatch(1);
        var missing = point(AT.minusSeconds(28_800), "0.0002");
        when(client.fetchFundingHistory(any(), any(), any())).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return List.of(missing);
        });
        doAnswer(invocation -> { invocation.callRealMethod(); completed.countDown(); return null; })
                .when(recovery).recover(any());
        service(Duration.ofMinutes(3)).start();
        try {
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var original = published();
            clock.now = AT.plusSeconds(120);
            release.countDown();
            assertThat(completed.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(published()).isSameAs(original);
            assertThat(published().receivedAt()).isEqualTo(AT);
            verify(history, times(1)).derivatives(any(), any());

            clock.now = AT.plusSeconds(121);
            service.refresh("BYBIT");
            assertThat(published().funding()).contains(missing);
            assertThat(published().receivedAt()).isEqualTo(clock.instant());
            verify(history, times(2)).derivatives(any(), any());
            assertThat(original.funding()).doesNotContain(missing);
        } finally { release.countDown(); }
    }

    @Test void failedBackfillDoesNotInvalidateSuccessfulLiveCollection() throws Exception {
        var completed = new CountDownLatch(1);
        when(client.fetchFundingHistory(any(), any(), any())).thenThrow(new IOException("fixture"));
        doAnswer(invocation -> { invocation.callRealMethod(); completed.countDown(); return null; })
                .when(recovery).recover(any());
        service(Duration.ofMinutes(3)).start();
        assertThat(completed.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(published()).isNotNull();
        assertThat(service.context().providers().stream().filter(p -> p.provider().equals("BYBIT")).findFirst().orElseThrow()
                .priceOiQuality()).isEqualTo("READY");
        assertThat(service.fundingRecoveryStatus().stream().filter(p -> p.provider().equals("BYBIT")).findFirst().orElseThrow()
                .state()).isEqualTo("RETRY_WAIT");
        verify(history, never()).failure(any(), any(), anyBoolean());
    }

    @Test @SuppressWarnings("unchecked")
    void recoveryStatusUsesTheSameSnapshotAndStalePolicyAsTheEngine() throws Exception {
        service(Duration.ofMinutes(1));
        var fresh = snapshot(AT);
        var ready = new DerivativesSnapshot(fresh.provider(), fresh.receivedAt(), fresh.source(),
                List.of(point(AT.minusSeconds(28_800), "0.0001"), point(AT, "0.0001")), fresh.openInterestBtc(),
                fresh.pricesUsdt(), fresh.openInterestBasis(), fresh.fundingSchedules(), fresh.fundingMetadataStatus());
        var observations = (Map<String, DerivativesEngine.Observation>) ReflectionTestUtils.getField(service, "observations");
        observations.put("BYBIT", new DerivativesEngine.Observation(true, ready, AT, null));
        clock.now = AT.plusSeconds(61);
        assertThat(new FundingIntervalPolicy().evaluate(ready, clock.instant()).status()).isEqualTo("READY");
        assertThat(service.context().providers().stream().filter(p -> p.provider().equals("BYBIT")).findFirst().orElseThrow()
                .fundingQuality()).isEqualTo("STALE");
        assertThat(service.fundingRecoveryStatus().stream().filter(p -> p.provider().equals("BYBIT")).findFirst().orElseThrow()
                .fundingQuality()).isEqualTo("STALE");
    }

    private static final class MutableClock extends Clock {
        private volatile Instant now;
        private MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
