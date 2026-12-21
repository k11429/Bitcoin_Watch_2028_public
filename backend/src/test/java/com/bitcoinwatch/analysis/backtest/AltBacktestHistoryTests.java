package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleData;
import com.bitcoinwatch.market.candle.CandleSource;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false","app.environment.enabled=false","app.derivatives.enabled=false","app.history-recovery.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:alt-backtest-history;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@Import(AltBacktestHistoryTests.TimeConfiguration.class)
class AltBacktestHistoryTests {
    static final Instant AT=Instant.parse("2026-09-17T04:31:00Z");
    static final BigDecimal PRICE=new BigDecimal("0.000012345678901234567890123456789");
    @TestConfiguration static class TimeConfiguration {
        @Bean @Primary Clock historyFixtureClock(){return new MutableClock();}
    }
    static final class MutableClock extends Clock {
        Instant at=AT;
        public ZoneId getZone(){return ZoneOffset.UTC;}
        public Clock withZone(ZoneId zone){return this;}
        public Instant instant(){return at;}
    }
    @Autowired AltBacktestHistoryStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock suppliedClock;
    @MockitoBean WatchlistDailyClient candles;
    @MockitoBean WatchlistMarketClient markets;
    MutableClock clock;
    @BeforeEach void reset() throws Exception {
        clock=(MutableClock)suppliedClock;clock.at=AT;
        jdbc.update("DELETE FROM alt_backtest_history_range");jdbc.update("DELETE FROM alt_backtest_candle");
        for(var provider:List.of(MarketDataProviderId.UPBIT,MarketDataProviderId.BINANCE_SPOT)){
            var market=WatchlistCatalog.find(provider.name(),provider==MarketDataProviderId.UPBIT?"KRW-SOL":"SOLUSDT");
            when(markets.listings(provider)).thenAnswer(i->new WatchlistMarketClient.Listings(Set.of(market.symbol()),clock.instant(),List.of(market),Set.of()));
        }
        when(candles.backtestPage(any(),anyString(),any(),any(),any())).thenAnswer(i->page(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3),i.getArgument(4)));
    }
    AltBacktestHistoryService service(int pages){return new AltBacktestHistoryService(store,candles,markets,
            new MarketDataProperties(true,null,null,null,null,null,null,null),clock,pages,Duration.ofMinutes(3));}
    BacktestEngine.Request request(String provider,String symbol,String timeframe,LocalDate from,LocalDate through){
        return new BacktestEngine.Request(provider,symbol,timeframe,from,through,new BigDecimal("0.05"),new BigDecimal("0.02"));
    }
    BacktestEngine.Request request(){return request("BINANCE_SPOT","SOLUSDT","4h",LocalDate.of(2026,9,1),LocalDate.of(2026,9,14));}
    List<CandleData> page(MarketDataProviderId provider,String symbol,CandleTimeframe tf,Instant from,Instant through){
        var rows=new ArrayList<CandleData>();
        for(Instant open=from;open.isBefore(through);open=tf.nextOpenTime(open))rows.add(bar(provider,symbol,tf,open,clock.instant(),PRICE));
        return rows;
    }
    CandleData bar(MarketDataProviderId provider,String symbol,CandleTimeframe tf,Instant open,Instant received,BigDecimal price){
        return new CandleData(provider,symbol,tf,open,tf.nextOpenTime(open),price,price.multiply(new BigDecimal("1.01")),price.multiply(new BigDecimal("0.99")),price,
                new BigDecimal("9.8765432109876543210987654321"),price.multiply(BigDecimal.TEN),true,CandleSource.REST,received,received);
    }
    CandleData receipt(CandleData c,CandleSource source,Instant event,Instant received){
        return new CandleData(c.provider(),c.symbol(),c.timeframe(),c.openTime(),c.closeTime(),c.openPrice(),c.highPrice(),c.lowPrice(),c.closePrice(),c.baseVolume(),c.quoteVolume(),c.closed(),source,event,received);
    }
    @Test void collectsExactWarmupAndHigherRangesWithoutTouchingBtcAndReusesAfterRestart(){
        var updates=new ArrayList<AltBacktestHistoryService.Progress>();
        var ready=service(80).prepare(request(),AT,updates::add);
        assertThat(ready.progress().status()).isEqualTo("READY");assertThat(ready.progress().completedRanges()).isEqualTo(2);
        assertThat(ready.series().keySet()).containsExactlyInAnyOrder("4h","1d");
        assertThat(ready.series().get("4h")).hasSize(334);assertThat(ready.series().get("1d")).hasSize(264);
        assertThat(ready.series().get("4h").getFirst().prices().close()).isEqualByComparingTo(PRICE);
        assertThat(ready.series().get("4h").getFirst().receivedAt()).isEqualTo(AT);
        assertThat(updates.getFirst().status()).isEqualTo("COLLECTING");assertThat(updates.getLast().status()).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_candles WHERE symbol='SOLUSDT'",Integer.class)).isZero();
        clearInvocations(candles);clock.at=AT.plusSeconds(10);
        var reused=service(80).prepare(request(),AT,ignored->{});
        assertThat(reused.progress().status()).isEqualTo("READY");assertThat(reused.series()).isEqualTo(ready.series());
        verifyNoInteractions(candles);
    }
    @Test void boundedPauseResumesOnlyUnfinishedExactRanges(){
        var paused=service(1).prepare(request(),AT,ignored->{});
        assertThat(paused.progress().status()).isEqualTo("PAUSED");assertThat(paused.series()).isEmpty();
        assertThat(paused.progress().storedCandles()).isEqualTo(200);
        var first=paused.progress().ranges().getFirst();assertThat(first.cursorBefore()).isBefore(first.through()).isAfter(first.from());
        var ready=service(80).prepare(request(),AT,ignored->{});
        assertThat(ready.progress().status()).isEqualTo("READY");assertThat(ready.progress().fetchedPages()).isEqualTo(4);
    }
    @Test void changedRequestedRangeCannotReuseAnUnrelatedCursor() throws Exception {
        service(80).prepare(request(),AT,ignored->{});clearInvocations(candles);
        var extended=request("BINANCE_SPOT","SOLUSDT","4h",LocalDate.of(2026,8,1),LocalDate.of(2026,9,14));
        var result=service(80).prepare(extended,AT,ignored->{});
        assertThat(result.progress().status()).isEqualTo("READY");assertThat(result.series().get("4h")).hasSize(520);
        verify(candles,atLeastOnce()).backtestPage(any(),anyString(),any(),any(),any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alt_backtest_history_range",Integer.class)).isEqualTo(4);
    }
    @Test void sourceFailureDoesNotAdvanceTheFailedPageAndCanResume() throws Exception {
        var attempts=new AtomicInteger();
        doAnswer(i->{
            if(attempts.incrementAndGet()==2)throw new java.io.IOException("fixture unavailable");
            return page(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3),i.getArgument(4));
        }).when(candles).backtestPage(any(),anyString(),any(),any(),any());
        var failed=service(80).prepare(request(),AT,ignored->{});
        assertThat(failed.progress().status()).isEqualTo("SOURCE_UNAVAILABLE");assertThat(failed.progress().storedCandles()).isEqualTo(200);
        assertThat(failed.progress().ranges().getFirst().status()).isEqualTo("SOURCE_UNAVAILABLE");
        assertThat(service(80).prepare(request(),AT,ignored->{}).progress().status()).isEqualTo("READY");
    }
    @Test void newReceiptTimesUseCompletedAsOfAndAreNeverBackdated() throws Exception {
        doAnswer(i->{
            clock.at=clock.at.plusSeconds(1);return page(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3),i.getArgument(4));
        }).when(candles).backtestPage(any(),anyString(),any(),any(),any());
        var result=service(80).prepare(request(),AT,ignored->{});
        assertThat(result.progress().status()).isEqualTo("READY");assertThat(result.asOf()).isAfter(AT);
        assertThat(result.series().values().stream().flatMap(List::stream)).allMatch(b->b.receivedAt().isAfter(AT)&&!b.receivedAt().isAfter(result.asOf()));
        assertThat(store.load(service(80).plan(request(),AT).getFirst(),AT)).isEmpty();
    }
    @Test void upbitEmptyHistoryIsExplicitAndInteriorMissingBarsAreNotInvented() throws Exception {
        doReturn(List.of()).when(candles).backtestPage(eq(MarketDataProviderId.UPBIT),anyString(),any(),any(),any());
        var input=request("UPBIT","KRW-SOL","1w",LocalDate.of(2026,8,1),LocalDate.of(2026,9,14));
        var result=service(80).prepare(input,AT,ignored->{});
        assertThat(result.progress().status()).isEqualTo("READY");assertThat(result.progress().ranges().getFirst().status()).isEqualTo("SOURCE_EXHAUSTED");
        assertThat(result.series().get("1w")).isEmpty();assertThat(result.progress().notes()).anyMatch(s->s.contains("원천 응답에 없어"));
        doAnswer(i->{
            var rows=page(i.getArgument(0),i.getArgument(1),i.getArgument(2),i.getArgument(3),i.getArgument(4));return rows.subList(1,rows.size());
        }).when(candles).backtestPage(eq(MarketDataProviderId.BINANCE_SPOT),anyString(),any(),any(),any());
        var gapped=service(80).prepare(request(),AT,ignored->{});
        assertThat(gapped.progress().status()).isEqualTo("READY");assertThat(gapped.series().get("4h")).hasSize(332);
        assertThat(gapped.progress().storedCandles()).isLessThan(gapped.progress().ranges().stream().mapToInt(AltBacktestHistoryService.RangeProgress::expectedIntervals).sum());
    }
    @Test void overlargeRangesAreRejectedBeforeInitializationOrNetworkCalls(){
        var input=request("BINANCE_SPOT","SOLUSDT","4h",LocalDate.of(2017,1,1),LocalDate.of(2026,9,14));
        assertThatThrownBy(()->service(80).validateRequest(input,AT)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("12,000");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alt_backtest_history_range",Integer.class)).isZero();verifyNoInteractions(candles,markets);
    }
    @Test void earliestWeeklyRequestWithNoClosedIntervalIsRejected(){
        var input=request("UPBIT","KRW-SOL","1w",LocalDate.of(2017,1,1),LocalDate.of(2017,1,1));
        assertThatThrownBy(()->service(80).validateRequest(input,AT)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("마감된 봉이 없어요");
        verifyNoInteractions(candles,markets);
    }
    @Test void malformedDuplicateFutureAndMisalignedPagesFailWithoutPersisting(){
        var market=WatchlistCatalog.find("BINANCE_SPOT","SOLUSDT");var tf=CandleTimeframe.HOUR_4;
        Instant from=Instant.parse("2026-09-01T00:00:00Z"),through=from.plusSeconds(2*14400L);
        var good=bar(market.provider(),market.symbol(),tf,from,AT,PRICE);
        var badPages=List.of(List.of(good,good),List.of(bar(market.provider(),market.symbol(),tf,from,AT.plusSeconds(1),PRICE)),
                List.of(bar(market.provider(),market.symbol(),tf,from.plusSeconds(3600),AT,PRICE)),
                List.of(bar(market.provider(),market.symbol(),tf,from,AT,BigDecimal.ZERO)),
                List.of(bar(market.provider(),"ETHUSDT",tf,from,AT,PRICE)),
                List.of(receipt(good,CandleSource.WEBSOCKET,AT,AT)),List.of(receipt(good,CandleSource.REST,AT,AT.minusSeconds(1))),
                List.of(receipt(good,CandleSource.REST,from.minusSeconds(1),AT)));
        for(var page:badPages)assertThatThrownBy(()->service(80).validatePage(page,market,tf,from,through,AT)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alt_backtest_candle",Integer.class)).isZero();
    }
    @Test void changedStoredPriceRollsBackPageAndLeavesOriginalReceiptUntouched(){
        var range=service(80).plan(request(),AT).getFirst();store.initialize(range);
        Instant from=range.through().minusSeconds(2*14400L);
        var first=bar(MarketDataProviderId.BINANCE_SPOT,"SOLUSDT",CandleTimeframe.HOUR_4,from,AT,PRICE);
        store.savePage(range,range.through(),from,List.of(first),true,"COLLECTING");
        var overlapping=new AltBacktestHistoryStore.Range(range.provider(),range.symbol(),range.timeframe(),range.from(),range.through().plusSeconds(14400));
        store.initialize(overlapping);clock.at=AT.plusSeconds(5);
        var newRow=bar(MarketDataProviderId.BINANCE_SPOT,"SOLUSDT",CandleTimeframe.HOUR_4,range.through(),clock.instant(),PRICE);
        var changed=bar(MarketDataProviderId.BINANCE_SPOT,"SOLUSDT",CandleTimeframe.HOUR_4,from,clock.instant(),PRICE.multiply(BigDecimal.TEN));
        assertThatThrownBy(()->store.savePage(overlapping,overlapping.through(),from,List.of(newRow,changed),true,"COLLECTING")).isInstanceOf(RuntimeException.class).hasMessageContaining("다른 과거 가격");
        assertThat(store.checkpoint(overlapping).cursorBefore()).isEqualTo(overlapping.through());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alt_backtest_candle",Integer.class)).isEqualTo(1);
        assertThat(store.load(range,clock.instant()).getFirst().receivedAt()).isEqualTo(AT);
    }
    @Test void currentCautionOrDelistingPreventsPageRequests() throws Exception {
        when(markets.listings(MarketDataProviderId.BINANCE_SPOT)).thenReturn(new WatchlistMarketClient.Listings(Set.of("SOLUSDT"),AT,List.of(),Set.of("SOLUSDT")));
        assertThat(service(80).prepare(request(),AT,ignored->{}).progress().status()).isEqualTo("CAUTION");verifyNoInteractions(candles);
        when(markets.listings(MarketDataProviderId.BINANCE_SPOT)).thenReturn(new WatchlistMarketClient.Listings(Set.of(),AT,List.of(),Set.of()));
        assertThat(service(80).prepare(request(),AT,ignored->{}).progress().status()).isEqualTo("NOT_LISTED");verifyNoInteractions(candles);
    }
}
