package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(properties={"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "app.environment.enabled=false", "app.derivatives.enabled=false", "app.history-recovery.enabled=false",
        "spring.datasource.url=${candle.recovery.test-url:jdbc:h2:mem:candle-recovery-tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE}",
        "spring.datasource.driver-class-name=${candle.recovery.test-driver:org.h2.Driver}",
        "spring.datasource.username=${candle.recovery.test-user:sa}", "spring.datasource.password="})
class CandleHistoryRecoveryTests {
    static final Instant TARGET=Instant.parse("2026-09-09T08:00:00Z");
    static final CandleTimeframe TF=CandleTimeframe.MINUTE_1;
    @Autowired CandleRecoveryStore store;
    @Autowired CandleIngestionService ingestion;
    @Autowired MarketCandleRepository candles;
    @Autowired JdbcTemplate jdbc;
    final MutableClock clock=new MutableClock(TARGET.plusSeconds(10));
    BinanceCandleRestClient binance;
    UpbitCandleRestClient upbit;

    @BeforeEach void resetData() throws Exception {
        // These tests clear fixture tables; never permit the operational database as an override.
        try(var connection=jdbc.getDataSource().getConnection()) {
            String url=connection.getMetaData().getURL();
            if(!url.startsWith("jdbc:h2:mem:candle-recovery-tests")
                    && !url.equals("jdbc:postgresql://127.0.0.1:55432/candle_recovery_test"))
                throw new IllegalStateException("Recovery tests require the dedicated fixture database");
        }
        jdbc.update("DELETE FROM candle_history_recovery_gap");
        jdbc.update("DELETE FROM candle_history_recovery");
        jdbc.update("DELETE FROM candle_rest_cooldown");
        candles.deleteAllInBatch();
        binance=mock(BinanceCandleRestClient.class); upbit=mock(UpbitCandleRestClient.class);
        when(binance.fetch(anyString(),any(),anyInt(),any(),any())).thenAnswer(a -> page(MarketDataProviderId.BINANCE_SPOT,
                a.getArgument(1),a.getArgument(3),a.getArgument(4)));
        when(upbit.fetch(anyString(),any(),anyInt(),any())).thenAnswer(a -> {
            CandleTimeframe tf=a.getArgument(1); int count=a.getArgument(2); Instant to=a.getArgument(3),from=to;
            for(int i=0;i<count;i++) from=tf.previousOpenTime(from);
            return page(MarketDataProviderId.UPBIT,tf,from,to).reversed();
        });
    }
    @ParameterizedTest @ValueSource(ints={1,2,7})
    void recoversEveryMinuteAfterDowntimeEvenWhenLiveAndRecentRowsArriveFirst(int days) {
        Instant from=TARGET.minus(Duration.ofDays(days));
        seedBoth(from,TF);
        // Recent backfill/live writes must not move the durable recovery watermark past the outage.
        for(var provider:List.of(MarketDataProviderId.BINANCE_SPOT,MarketDataProviderId.UPBIT))
            ingestion.upsert(bar(provider,TF,TARGET.minusSeconds(60)));
        var worker=worker(List.of(TF),ingestion,true); worker.start();
        try {
            int pages=(int)Math.ceil(days*1440.0/200);
            for(int i=0;i<pages;i++) { worker.reconcile(); advance(5); }
            Instant caughtUpTo=TF.floorOpenTime(clock.instant().minusSeconds(8));
            for(var provider:List.of(MarketDataProviderId.BINANCE_SPOT,MarketDataProviderId.UPBIT)) {
                var state=store.state(key(provider,TF));
                assertThat(state.cursor()).isEqualTo(caughtUpTo);
                assertThat(state.status()).isEqualTo("CAUGHT_UP");
                assertThat(state.unresolvedWindows()).isZero();
                assertThat(store.missing(state.key(),from,caughtUpTo)).isZero();
            }
            assertThat(candles.count()).isEqualTo(TF.intervalsBetween(from,caughtUpTo)*2);
            assertThat(store.gaps()).isEmpty();
        } finally { worker.stop(); }
    }
    @Test void resumesCommittedPageAfterASecondShutdownWithoutTrustingTheLatestRow() {
        Instant from=TARGET.minus(Duration.ofDays(7)); seedBoth(from,TF);
        var first=worker(List.of(TF),ingestion,true); first.start(); first.reconcile(); first.stop();
        Instant cursor=from.plusSeconds(200*60);
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).cursor()).isEqualTo(cursor);
        advance(5);
        var second=worker(List.of(TF),ingestion,true); second.start();
        try {
            second.reconcile();
            assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).cursor()).isEqualTo(cursor.plusSeconds(200*60));
            assertThat(store.state(key(MarketDataProviderId.BINANCE_SPOT,TF)).savedPages()).isEqualTo(2);
        } finally { second.stop(); }
    }
    @Test void committedPartialRowsReplayIdempotentlyWhenSavingAPageFails() {
        Instant from=TARGET.minus(Duration.ofDays(1)); seedBoth(from,TF);
        var failing=mock(CandleIngestionService.class);
        int[] calls={0};
        when(failing.upsert(any())).thenAnswer(a -> {
            if(++calls[0]==11) throw new IllegalStateException("simulated DB interruption");
            return ingestion.upsert(a.getArgument(0));
        });
        var first=worker(List.of(TF),failing,true); first.start(); first.reconcile(); first.stop();
        var key=key(MarketDataProviderId.BINANCE_SPOT,TF);
        assertThat(store.state(key).cursor()).isEqualTo(from);
        assertThat(store.state(key).status()).isEqualTo("RETRY_WAIT");
        advance(11);
        var second=worker(List.of(TF),ingestion,true); second.start(); second.reconcile(); second.stop();
        assertThat(store.state(key).cursor()).isEqualTo(from.plusSeconds(200*60));
        assertThat(store.missing(key,from,from.plusSeconds(200*60))).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_candles WHERE provider='BINANCE_SPOT'",Long.class)).isEqualTo(200);
    }
    @Test void sourceMissingWindowStaysPartialAcrossRestartAndIsRetriedWithoutFakeCandles() throws Exception {
        Instant from=TARGET.minusSeconds(60);
        initializeBoth(from,TF);
        doReturn(List.of()).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var first=worker(List.of(TF),ingestion,true); first.start(); first.reconcile(); first.stop();
        var key=key(MarketDataProviderId.UPBIT,TF);
        assertThat(store.state(key).status()).isEqualTo("PARTIAL");
        assertThat(store.gaps()).singleElement().satisfies(g -> {
            assertThat(g.from()).isEqualTo(from); assertThat(g.missingCandles()).isEqualTo(1);
        });
        assertThat(candles.count()).isEqualTo(1); // Binance only
        clock.now=clock.now.plusSeconds(21600);
        doReturn(List.of(bar(MarketDataProviderId.UPBIT,TF,from))).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var second=worker(List.of(TF),ingestion,true); second.start(); second.reconcile(); second.stop();
        assertThat(store.gaps()).isEmpty();
        assertThat(store.state(key).cursor()).isEqualTo(TARGET); // Gap retries never jump the forward cursor.
        assertThat(store.state(key).status()).isEqualTo("RECOVERING");
        assertThat(store.missing(key,from,TARGET)).isZero();
    }
    @Test void upbitCanReturnOlderNoTradeRowsButThoseAreNotInsertedOrDeclaredComplete() throws Exception {
        initializeBoth(TARGET.minusSeconds(60),TF);
        doReturn(List.of(bar(MarketDataProviderId.UPBIT,TF,TARGET.minusSeconds(120)))).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).status()).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_candles WHERE provider='UPBIT'",Long.class)).isZero();
    }
    @Test void networkFailureDoesNotAdvanceAndDoesNotBlockOtherProvider() throws Exception {
        initializeBoth(TARGET.minusSeconds(60),TF);
        doThrow(new IOException("unavailable")).when(binance).fetch(anyString(),any(),anyInt(),any(),any());
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.state(key(MarketDataProviderId.BINANCE_SPOT,TF)).cursor()).isEqualTo(TARGET.minusSeconds(60));
        assertThat(store.state(key(MarketDataProviderId.BINANCE_SPOT,TF)).status()).isEqualTo("RETRY_WAIT");
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).status()).isEqualTo("CAUGHT_UP");
    }
    @Test void repeatedOrWrongBoundaryPageIsRejectedBeforeAnyWrites() throws Exception {
        initializeBoth(TARGET.minusSeconds(120),TF);
        var bar=bar(MarketDataProviderId.UPBIT,TF,TARGET.minusSeconds(60));
        doReturn(List.of(bar,bar)).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).cursor()).isEqualTo(TARGET.minusSeconds(120));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_candles WHERE provider='UPBIT'",Long.class)).isZero();
    }
    @Test void restartHonorsDurableRateLimitWait() throws Exception {
        initializeBoth(TARGET.minusSeconds(60),TF);
        Instant retryAt=clock.instant().plusSeconds(120);
        doThrow(new UpbitCandleRestClient.RateLimitedException(retryAt)).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var first=worker(List.of(TF),ingestion,true); first.start(); first.reconcile(); first.stop();
        advance(119);
        var second=worker(List.of(TF),ingestion,true); second.start(); second.reconcile(); second.stop();
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).nextAttempt()).isEqualTo(retryAt);
        verify(upbit,times(1)).fetch(anyString(),any(),anyInt(),any());
    }
    @Test void shutdownWhileResponseIsInFlightDoesNotCommitOrAdvance() throws Exception {
        initializeBoth(TARGET.minusSeconds(60),TF);
        var worker=worker(List.of(TF),ingestion,true);
        doAnswer(a -> {
            worker.stop(); return page(MarketDataProviderId.BINANCE_SPOT,TF,TARGET.minusSeconds(60),TARGET);
        }).when(binance).fetch(anyString(),any(),anyInt(),any(),any());
        worker.start(); worker.reconcile();
        assertThat(candles.count()).isZero();
        assertThat(store.state(key(MarketDataProviderId.BINANCE_SPOT,TF)).cursor()).isEqualTo(TARGET.minusSeconds(60));
    }
    @Test void disabledWorkerDoesNotStartOrFetch() {
        var worker=worker(List.of(TF),ingestion,false); worker.start(); worker.reconcile();
        assertThat(worker.isRunning()).isFalse(); verifyNoInteractions(binance,upbit); assertThat(store.states()).isEmpty();
    }
    @Test void monthAndWeekWindowsFollowUtcCalendarAcrossLeapFebruary() {
        clock.now=Instant.parse("2024-04-01T00:00:10Z");
        var month=CandleTimeframe.MONTH_1; var week=CandleTimeframe.WEEK_1;
        initializeBoth(Instant.parse("2024-01-01T00:00:00Z"),month);
        initializeBoth(Instant.parse("2024-02-26T00:00:00Z"),week);
        var worker=worker(List.of(month,week),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.states()).hasSize(4).allSatisfy(s -> {
            assertThat(s.cursor()).isEqualTo(Instant.parse("2024-04-01T00:00:00Z"));
            assertThat(s.status()).isEqualTo("CAUGHT_UP");
        });
        assertThat(candles.count()).isEqualTo(16); // 3 months and 5 weeks, for each provider
    }
    @Test void ongoingCandleIsNeverFetchedAtExactCloseBoundary() {
        clock.now=TARGET;
        initializeBoth(TARGET.minusSeconds(120),TF);
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.states()).allSatisfy(s -> assertThat(s.cursor()).isEqualTo(TARGET.minusSeconds(60)));
    }

    @Test void initialUpgradeStartsAtOldestStoredBarNotBeforeTheAvailableMonthlyHistory() {
        var tf=CandleTimeframe.MONTH_1;
        Instant oldest=Instant.parse("2020-01-01T00:00:00Z"); seedBoth(oldest,tf);
        var state=store.initialize(key(MarketDataProviderId.UPBIT,tf),tf.floorOpenTime(clock.instant()),250,clock.instant());
        assertThat(state.from()).isEqualTo(oldest);
        assertThat(state.cursor()).isEqualTo(oldest);
    }

    @Test void emptyDatabaseBootstrapsConfiguredBarsAndNeverResetsAnExistingWatermark() {
        var k=key(MarketDataProviderId.BINANCE_SPOT,TF);
        var initial=store.initialize(k,TARGET,250,clock.instant());
        assertThat(initial.from()).isEqualTo(TARGET.minusSeconds(250*60));
        var again=store.initialize(k,TARGET.plus(Duration.ofDays(7)),250,clock.instant().plus(Duration.ofDays(7)));
        assertThat(again.cursor()).isEqualTo(initial.cursor());
    }

    @Test void partialPageKeepsOnlyRealRowsAndPersistsMissingCoverage() throws Exception {
        Instant from=TARGET.minusSeconds(120); initializeBoth(from,TF);
        doReturn(List.of(bar(MarketDataProviderId.UPBIT,TF,from))).when(upbit).fetch(anyString(),any(),anyInt(),any());
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.gaps()).singleElement().satisfies(g -> assertThat(g.missingCandles()).isEqualTo(1));
        assertThat(store.state(key(MarketDataProviderId.UPBIT,TF)).status()).isEqualTo("PARTIAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_candles WHERE provider='UPBIT'",Long.class)).isEqualTo(1);
    }

    @Test void historicalGapInsideExistingRowsIsRepairedOnFirstUpgrade() {
        Instant from=TARGET.minusSeconds(180); seedBoth(from,TF); seedBoth(TARGET.minusSeconds(60),TF);
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(candles.count()).isEqualTo(6);
        assertThat(store.states()).allSatisfy(s -> assertThat(s.status()).isEqualTo("CAUGHT_UP"));
    }

    @Test void aFailedCheckpointLeavesTheCursorBehindAlreadyCommittedCandles() {
        Instant from=TARGET.minusSeconds(120); initializeBoth(from,TF);
        var k=key(MarketDataProviderId.BINANCE_SPOT,TF); var state=store.state(k);
        ingestion.upsertAll(page(k.provider(),TF,from,TARGET));
        assertThatThrownBy(() -> store.saved(state,from,TARGET.plusSeconds(60),TARGET,null,clock.instant()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(store.state(k).cursor()).isEqualTo(from);
        var worker=worker(List.of(TF),ingestion,true); worker.start(); worker.reconcile(); worker.stop();
        assertThat(store.state(k).cursor()).isEqualTo(TARGET);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_candles WHERE provider='BINANCE_SPOT'",Long.class)).isEqualTo(2);
    }

    @Test void providerCooldownSurvivesNewClientsAndBlocksOtherTimeframesAndRecentRequests() {
        var http=mock(java.net.http.HttpClient.class);
        var mapper=mock(CandlePayloadMapper.class);
        var market=UpbitCandleCloseVerifierTests.market();
        var props=UpbitCandleCloseVerifierTests.properties(List.of(TF));
        Instant until=clock.instant().plusSeconds(600);
        store.blockRequests("UPBIT",until); store.blockRequests("BINANCE_SPOT",until);
        // A shorter later header must not shorten a previously persisted ban.
        store.blockRequests("UPBIT",clock.instant().plusSeconds(60));
        var restoredStore=new CandleRecoveryStore(jdbc);
        var newUpbit=new UpbitCandleRestClient(http,mapper,props,market,clock,restoredStore);
        var newBinance=new BinanceCandleRestClient(http,mapper,props,market,clock,restoredStore);
        assertThatThrownBy(() -> newUpbit.fetch("KRW-BTC",CandleTimeframe.HOUR_1,200,null))
                .isInstanceOfSatisfying(UpbitCandleRestClient.RateLimitedException.class,e -> assertThat(e.retryAt).isEqualTo(until));
        assertThatThrownBy(() -> newBinance.fetch("BTCUSDT",CandleTimeframe.DAY_1,250,null,null))
                .isInstanceOf(BinanceCandleRestClient.RateLimitedException.class);
        verifyNoInteractions(http);
    }
    private void seedBoth(Instant from,CandleTimeframe tf) {
        for(var p:List.of(MarketDataProviderId.BINANCE_SPOT,MarketDataProviderId.UPBIT)) ingestion.upsert(bar(p,tf,from));
    }
    private void initializeBoth(Instant from,CandleTimeframe tf) {
        for(var p:List.of(MarketDataProviderId.BINANCE_SPOT,MarketDataProviderId.UPBIT)) {
            var k=key(p,tf); store.initialize(k,from,0,clock.instant());
        }
    }
    private CandleHistoryRecovery worker(List<CandleTimeframe> frames,CandleIngestionService writer,boolean enabled) {
        var bin=new MarketDataProperties.ProviderSettings("BTCUSDT",URI.create("https://example.test"),URI.create("wss://example.test"));
        var up=new MarketDataProperties.ProviderSettings("KRW-BTC",URI.create("https://example.test"),URI.create("wss://example.test"));
        var market=new MarketDataProperties(true,Duration.ofSeconds(15),Duration.ofSeconds(30),Duration.ofSeconds(10),
                Duration.ofSeconds(1),Duration.ofSeconds(30),bin,up);
        var props=new CandleDataProperties(true,250,Duration.ofMinutes(15),frames,URI.create("https://example.test"),URI.create("https://example.test"));
        return new CandleHistoryRecovery(store,writer,binance,upbit,props,market,clock,enabled,() -> mock(ScheduledExecutorService.class));
    }
    private CandleRecoveryStore.Key key(MarketDataProviderId p,CandleTimeframe tf) {
        return new CandleRecoveryStore.Key(p,p==MarketDataProviderId.UPBIT?"KRW-BTC":"BTCUSDT",tf);
    }
    private List<CandleData> page(MarketDataProviderId provider,CandleTimeframe tf,Instant from,Instant to) {
        var page=new ArrayList<CandleData>();
        for(Instant open=from;open.isBefore(to);open=tf.nextOpenTime(open)) page.add(bar(provider,tf,open));
        return page;
    }
    private CandleData bar(MarketDataProviderId provider,CandleTimeframe tf,Instant open) {
        return new CandleData(provider,key(provider,tf).symbol(),tf,open,tf.nextOpenTime(open),
                BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ONE,BigDecimal.TEN,
                true,CandleSource.REST,tf.nextOpenTime(open).minusMillis(1),clock.instant());
    }
    // Model time passing during recovery: the worker must also catch the newly closed bars.
    private void advance(long seconds) { clock.now=clock.now.plusSeconds(seconds); }
    static class MutableClock extends Clock {
        Instant now;
        MutableClock(Instant now) { this.now=now; }
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    }
}
