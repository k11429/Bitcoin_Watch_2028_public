package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

class UpbitCandleCloseVerifierTests {
    static final Instant NOW = Instant.parse("2026-09-09T08:05:10Z");
    final MutableClock clock = new MutableClock(NOW);
    final MarketCandleRepository repository = mock(MarketCandleRepository.class);
    final UpbitCandleRestClient client = mock(UpbitCandleRestClient.class);
    final CandleIngestionService ingestion = mock(CandleIngestionService.class);
    final ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
    UpbitCandleCloseVerifier verifier;

    @AfterEach void stop() { if (verifier != null) verifier.stop(); }

    @Test void requestsOnlyExpiredRangeAndConfirmsFinalRestRows() throws Exception {
        start(true);
        var newest = data(NOW.minusSeconds(70), CandleTimeframe.MINUTE_1, false, CandleSource.WEBSOCKET);
        var oldest = data(NOW.minusSeconds(190), CandleTimeframe.MINUTE_1, false, CandleSource.WEBSOCKET);
        whenPending(List.of(entity(newest), entity(oldest)), List.of());
        var result = List.of(rest(oldest.openTime()), rest(newest.openTime().minusSeconds(60)), rest(newest.openTime()));
        when(client.fetch("KRW-BTC", CandleTimeframe.MINUTE_1, 3, newest.closeTime())).thenReturn(result);
        verifier.reconcile();
        verify(ingestion).upsertAll(result);
        verify(repository, times(2)).findPendingCloseVerification(eq(MarketDataProviderId.UPBIT), eq("KRW-BTC"),
                eq(CandleTimeframe.MINUTE_1), any(), eq(NOW.minusSeconds(3)), eq(CandleSource.WEBSOCKET), any());
        verifier.reconcile();
        verify(client, times(1)).fetch(anyString(), any(), anyInt(), any());
    }

    @Test void noPendingCandlesMeansNoNetworkRequest() {
        start(true);
        verifier.reconcile();
        verifyNoInteractions(client, ingestion);
    }

    @Test void failureBacksOffThenRetriesWithoutTimerBasedFinalization() throws Exception {
        start(true);
        var pending = List.of(entity(data(NOW.minusSeconds(70), CandleTimeframe.MINUTE_1, false, CandleSource.WEBSOCKET)));
        whenPending(pending, pending, List.of());
        when(client.fetch(anyString(), any(), anyInt(), any())).thenThrow(new IOException("network"))
                .thenReturn(List.of(rest(NOW.minusSeconds(70))));
        verifier.reconcile();
        verifyNoInteractions(ingestion);
        clock.now = NOW.plusSeconds(4); verifier.reconcile();
        verify(client, times(1)).fetch(anyString(), any(), anyInt(), any());
        clock.now = NOW.plusSeconds(5); verifier.reconcile();
        verify(client, times(2)).fetch(anyString(), any(), anyInt(), any());
        verify(ingestion).upsertAll(anyList());
    }

    @Test void emptyOrMissingResponseKeepsPendingAndDoesNotFabricateCandles() throws Exception {
        start(true);
        var pending = List.of(entity(data(NOW.minusSeconds(70), CandleTimeframe.MINUTE_1, false, CandleSource.WEBSOCKET)));
        whenPending(pending, pending, pending, pending);
        when(client.fetch(anyString(), any(), anyInt(), any())).thenReturn(List.of());
        verifier.reconcile();
        clock.now = NOW.plusSeconds(5); verifier.reconcile();
        verify(client, times(2)).fetch(anyString(), any(), anyInt(), any());
        verify(ingestion, times(2)).upsertAll(List.of());
    }

    @Test void rejectsAStillOpenOrOutsideRequestedCandleBeforeSavingAnything() throws Exception {
        start(true);
        var pending = List.of(entity(data(NOW.minusSeconds(70), CandleTimeframe.MINUTE_1, false, CandleSource.WEBSOCKET)));
        whenPending(pending);
        when(client.fetch(anyString(), any(), anyInt(), any())).thenReturn(List.of(rest(NOW.minusSeconds(10))));
        verifier.reconcile();
        verifyNoInteractions(ingestion);
    }

    @Test void rejectsDuplicateResponseIdentitiesBeforeSavingAnything() throws Exception {
        start(true);
        var row = rest(NOW.minusSeconds(70));
        whenPending(List.of(entity(row)));
        when(client.fetch(anyString(), any(), anyInt(), any())).thenReturn(List.of(row, row));
        verifier.reconcile();
        verifyNoInteractions(ingestion);
    }

    @Test void failedPersistenceIsRetried() throws Exception {
        start(true);
        whenPending(List.of(entity(rest(NOW.minusSeconds(70)))));
        when(client.fetch(anyString(), any(), anyInt(), any())).thenReturn(List.of(rest(NOW.minusSeconds(70))));
        doThrow(new IllegalStateException("database unavailable")).when(ingestion).upsertAll(anyList());
        verifier.reconcile();
        clock.now = NOW.plusSeconds(5); verifier.reconcile();
        verify(ingestion, times(2)).upsertAll(anyList());
    }

    @Test void sharedRateLimitCooldownIsRespected() throws Exception {
        start(true);
        whenPending(List.of(entity(rest(NOW.minusSeconds(70)))));
        when(client.fetch(anyString(), any(), anyInt(), any()))
                .thenThrow(new UpbitCandleRestClient.RateLimitedException(NOW.plusSeconds(120)));
        verifier.reconcile();
        clock.now = NOW.plusSeconds(119); verifier.reconcile();
        verify(client, times(1)).fetch(anyString(), any(), anyInt(), any());
        clock.now = NOW.plusSeconds(120); verifier.reconcile();
        verify(client, times(2)).fetch(anyString(), any(), anyInt(), any());
    }

    @Test void stoppedOrRestartedWorkerCannotApplyItsOldResponse() throws Exception {
        start(true);
        whenPending(List.of(entity(rest(NOW.minusSeconds(70)))));
        when(client.fetch(anyString(), any(), anyInt(), any())).thenAnswer(call -> {
            verifier.stop(); verifier.start(); return List.of(rest(NOW.minusSeconds(70)));
        });
        verifier.reconcile();
        verifyNoInteractions(ingestion);
    }

    @Test void disabledWorkerDoesNotScheduleOrRead() {
        start(false);
        verifier.reconcile();
        assertThat(verifier.isRunning()).isFalse();
        verifyNoInteractions(scheduler, repository, client, ingestion);
    }

    @Test void duplicateStartDoesNotCreateAnotherSchedule() {
        start(true); verifier.start();
        verify(scheduler, times(1)).scheduleWithFixedDelay(any(Runnable.class), eq(2L), eq(5L), eq(TimeUnit.SECONDS));
    }

    @Test void oneTimeframeFailureDoesNotPreventAnotherTimeframe() throws Exception {
        verifier = new UpbitCandleCloseVerifier(repository, client, ingestion,
                properties(List.of(CandleTimeframe.MINUTE_1, CandleTimeframe.MINUTE_5)), market(), clock, true, () -> scheduler);
        verifier.start();
        var minute = rest(NOW.minusSeconds(70));
        var five = data(NOW.minusSeconds(310), CandleTimeframe.MINUTE_5, true, CandleSource.REST);
        when(repository.findPendingCloseVerification(any(), anyString(), eq(CandleTimeframe.MINUTE_1), any(), any(), any(), any()))
                .thenReturn(List.of(entity(minute)));
        when(repository.findPendingCloseVerification(any(), anyString(), eq(CandleTimeframe.MINUTE_5), any(), any(), any(), any()))
                .thenReturn(List.of(entity(five)), List.of());
        when(client.fetch(anyString(), eq(CandleTimeframe.MINUTE_1), anyInt(), any())).thenThrow(new IOException());
        when(client.fetch(anyString(), eq(CandleTimeframe.MINUTE_5), anyInt(), any())).thenReturn(List.of(five));
        verifier.reconcile();
        verify(ingestion).upsertAll(List.of(five));
    }

    @SafeVarargs final void whenPending(List<MarketCandle> first, List<MarketCandle>... next) {
        when(repository.findPendingCloseVerification(any(), anyString(), any(), any(), any(), any(), any(Pageable.class)))
                .thenReturn(first, next);
    }
    void start(boolean enabled) {
        verifier = new UpbitCandleCloseVerifier(repository, client, ingestion,
                properties(List.of(CandleTimeframe.MINUTE_1)), market(), clock, enabled, () -> scheduler);
        verifier.start();
    }
    static CandleData rest(Instant open) { return data(open, CandleTimeframe.MINUTE_1, true, CandleSource.REST); }
    static CandleData data(Instant open, CandleTimeframe timeframe, boolean closed, CandleSource source) {
        return new CandleData(MarketDataProviderId.UPBIT, "KRW-BTC", timeframe, open, timeframe.nextOpenTime(open),
                BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ONE, BigDecimal.TEN,
                closed, source, timeframe.nextOpenTime(open).minusSeconds(1), NOW);
    }
    static MarketCandle entity(CandleData data) { return MarketCandle.create(data, NOW); }
    static CandleDataProperties properties(List<CandleTimeframe> timeframes) {
        return new CandleDataProperties(true, 250, Duration.ofMinutes(15), timeframes,
                URI.create("https://example.test/binance"), URI.create("https://example.test/candles"));
    }
    static MarketDataProperties market() {
        var provider = new MarketDataProperties.ProviderSettings("KRW-BTC", URI.create("https://example.test"), URI.create("wss://example.test"));
        return new MarketDataProperties(true, Duration.ofSeconds(15), Duration.ofSeconds(30), Duration.ofSeconds(10),
                Duration.ofSeconds(1), Duration.ofSeconds(30), provider, provider);
    }
    static final class MutableClock extends Clock {
        Instant now;
        MutableClock(Instant now) { this.now = now; }
        @Override public Instant instant() { return now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
    }
}
