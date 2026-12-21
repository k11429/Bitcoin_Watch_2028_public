package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.watchlist.WatchlistStore;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

class AltBacktestServiceTests {
    final Instant at=AltBacktestEngineTests.AT;
    final BacktestDataStore btc=mock(BacktestDataStore.class);
    final BacktestEngine engine=mock(BacktestEngine.class);
    final AltBacktestHistoryService history=mock(AltBacktestHistoryService.class);
    final WatchlistStore watchlist=mock(WatchlistStore.class);
    final BacktestEngine.Request request=AltBacktestEngineTests.alt();
    final BacktestService service=new BacktestService(btc,engine,Clock.fixed(at,ZoneOffset.UTC),history,watchlist);
    List<WatchlistStore.Entry> member(){return List.of(new WatchlistStore.Entry(request.provider(),request.symbol(),at));}
    AltBacktestHistoryService.Progress progress(String status){return new AltBacktestHistoryService.Progress(status,2,2,3,510,List.of(),List.of("가상 검수 자료"));}
    @AfterEach void stop(){service.close();}

    @Test void aNewCollectionSnapshotIncludesRowsReceivedAfterTheOriginalRequest() throws Exception {
        when(watchlist.list(12)).thenReturn(member());
        Instant snapshot=at.plusSeconds(30);
        var original=BacktestEngineTests.bar(Instant.parse("2026-09-11T00:00:00Z"),24,"100");
        Map<String,List<TimingEngine.Bar>> rows=Map.of("1d",List.of(new TimingEngine.Bar(original.prices(),original.closeTime(),at.plusSeconds(15),true)));
        var ready=progress("READY");
        when(history.prepare(eq(request),eq(at),any())).thenAnswer(invocation->{
            Consumer<AltBacktestHistoryService.Progress> callback=invocation.getArgument(2);callback.accept(progress("COLLECTING"));
            return new AltBacktestHistoryService.Prepared(rows,ready,snapshot);
        });
        var report=BacktestEngineTests.engine().run(request,rows,snapshot);
        when(engine.run(request,rows,snapshot)).thenReturn(report);
        var started=service.start(request,12L);var completed=terminal(started.id());
        assertThat(started.status()).isEqualTo("COLLECTING");assertThat(completed.status()).isEqualTo("COMPLETED");
        assertThat(completed.requestedAt()).isEqualTo(at);assertThat(completed.result().asOf()).isEqualTo(snapshot);
        assertThat(completed.result().coverage().getFirst().candles()).isEqualTo(1);
        assertThat(completed.accountId()).isEqualTo(12);assertThat(completed.history()).isEqualTo(ready);
        verify(engine).run(request,rows,snapshot);verifyNoInteractions(btc);
    }
    @Test void identicalRequestsFromDifferentAccountsNeverRevealAnotherJob() throws Exception {
        when(watchlist.list(anyLong())).thenReturn(member());
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(history.prepare(eq(request),eq(at),any())).thenAnswer(invocation->{entered.countDown();release.await(5,TimeUnit.SECONDS);return new AltBacktestHistoryService.Prepared(Map.of(),progress("PAUSED"),at.plusSeconds(1));});
        var job=service.start(request,12L);
        try{
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            assertThat(service.start(request,12L).id()).isEqualTo(job.id());
            assertStatus(()->service.start(request,13L),HttpStatus.TOO_MANY_REQUESTS);
            assertStatus(()->service.get(job.id(),13L),HttpStatus.NOT_FOUND);
            assertThat(service.get(job.id(),12L).accountId()).isEqualTo(12);
        }finally{release.countDown();}
        assertThat(terminal(job.id()).status()).isEqualTo("FAILED");
    }
    @Test void memberDeletionAfterCollectionPreventsExecutionAndResultReads() throws Exception {
        when(watchlist.list(12)).thenReturn(member());
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        when(history.prepare(eq(request),eq(at),any())).thenAnswer(invocation->{entered.countDown();release.await(5,TimeUnit.SECONDS);return new AltBacktestHistoryService.Prepared(Map.of(),progress("READY"),at.plusSeconds(1));});
        var job=service.start(request,12L);
        try{
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();when(watchlist.list(12)).thenReturn(List.of());
            assertStatus(()->service.get(job.id(),12L),HttpStatus.NOT_FOUND);
        }finally{release.countDown();}
        assertThat(terminal(job.id()).status()).isEqualTo("FAILED");verifyNoInteractions(engine,btc);
    }
    @Test void membershipIsCheckedAgainBeforeAnyCollectionStarts() throws Exception {
        when(watchlist.list(12)).thenReturn(member(),List.of());
        var job=service.start(request,12L);
        assertThat(terminal(job.id()).status()).isEqualTo("FAILED");
        verify(history,never()).prepare(any(),any(),any());verifyNoInteractions(engine,btc);
    }
    @Test void arbitraryAltOrMissingOwnerCannotStartCollection(){
        when(watchlist.list(12)).thenReturn(List.of());
        assertStatus(()->service.start(request,null),HttpStatus.UNAUTHORIZED);
        assertStatus(()->service.start(request,12L),HttpStatus.NOT_FOUND);
        verifyNoInteractions(history,engine,btc);
    }
    @Test void pausedCollectionKeepsProgressAndNeverRunsOnEmptyOrBtcData() throws Exception {
        when(watchlist.list(12)).thenReturn(member());var paused=progress("PAUSED");
        when(history.prepare(eq(request),eq(at),any())).thenReturn(new AltBacktestHistoryService.Prepared(Map.of(),paused,at.plusSeconds(1)));
        var job=terminal(service.start(request,12L).id());
        assertThat(job.status()).isEqualTo("FAILED");assertThat(job.result()).isNull();assertThat(job.history()).isEqualTo(paused);
        assertThat(job.error()).contains("저장한 범위부터");verifyNoInteractions(engine,btc);
    }
    @Test void storedJobsStayBoundedToEightOwnerScopedResults() throws Exception {
        when(watchlist.list(12)).thenReturn(member());
        when(history.prepare(eq(request),eq(at),any())).thenReturn(new AltBacktestHistoryService.Prepared(Map.of(),progress("PAUSED"),at.plusSeconds(1)));
        UUID first=null,last=null;
        for(int index=0;index<9;index++){var job=service.start(request,12L);if(first==null)first=job.id();last=job.id();terminal(job.id());}
        UUID evicted=first;assertStatus(()->service.get(evicted,12L),HttpStatus.NOT_FOUND);
        assertThat(service.get(last,12L).status()).isEqualTo("FAILED");
    }
    private BacktestService.Job terminal(UUID id) throws InterruptedException {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);BacktestService.Job job;
        do{job=service.get(id);if(!Set.of("COLLECTING","RUNNING").contains(job.status()))return job;Thread.sleep(10);}while(System.nanoTime()<deadline);
        fail("backtest fixture did not finish");return job;
    }
    private void assertStatus(org.assertj.core.api.ThrowableAssert.ThrowingCallable call,HttpStatus status){
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode()).isEqualTo(status));
    }
}
