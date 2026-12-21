package com.bitcoinwatch.analysis.timing;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.CandleData;
import com.bitcoinwatch.market.candle.CandleSource;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

class AltRuleHistoryServiceTests {
    final WatchlistDailyClient candles=mock(WatchlistDailyClient.class);
    final WatchlistMarketClient client=mock(WatchlistMarketClient.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final ObjectMapper json=new ObjectMapper();
    final WatchlistCatalog.Market market=WatchlistCatalog.find("UPBIT","KRW-ETH");
    final MutableClock clock=new MutableClock();
    AltRuleHistoryService service;
    static final class MutableClock extends Clock {
        Instant at=Instant.parse("2026-09-14T04:10:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId zone){return this;} public Instant instant(){return at;}
    }
    @AfterEach void stop(){if(service!=null)service.close();}
    void create(boolean enabled){
        service=new AltRuleHistoryService(candles,client,new MarketDataProperties(enabled,null,null,null,null,null,null,null),jdbc,json,clock);
    }
    AltRuleHistoryService.Snapshot snapshot(boolean listed,boolean caution,Instant fetched){
        var series=new LinkedHashMap<String,List<CandleData>>();
        for(var tf:AltRuleHistoryService.FRAMES){
            Instant end=tf.floorOpenTime(clock.instant());
            series.put(tf.code(),List.of(new CandleData(market.provider(),market.symbol(),tf,tf.previousOpenTime(end),end,
                    BigDecimal.TEN,BigDecimal.TEN,BigDecimal.ONE,BigDecimal.TEN,BigDecimal.ONE,BigDecimal.TEN,true,CandleSource.REST,end,fetched)));
        }
        return new AltRuleHistoryService.Snapshot(market.key(),listed,caution,fetched,fetched,Map.copyOf(series));
    }
    void cache(AltRuleHistoryService.Snapshot snapshot){
        when(jdbc.queryForList("SELECT payload_json FROM watchlist_market_cache WHERE market_key=?",String.class,"RULES:"+market.key()))
                .thenReturn(List.of(json.writeValueAsString(snapshot)));
    }
    AltRuleHistoryService.View settled() throws Exception {
        for(int i=0;i<200;i++){var view=service.view(market);if(!view.source().refreshing())return view;Thread.sleep(10);}
        throw new AssertionError("worker did not settle");
    }
    @Test void disabledDoesNotFetchEvenWithPreviouslyValidCache(){
        cache(snapshot(true,false,clock.instant()));create(false);
        var view=service.view(market);
        assertThat(view.source().status()).isEqualTo("DISABLED");assertThat(view.candles()).isEmpty();verifyNoInteractions(client,candles);
    }
    @Test void validCachedWindowsAreSharedAndNotFetchedOnEveryRead(){
        cache(snapshot(true,false,clock.instant()));create(true);
        var view=service.view(market);
        assertThat(view.source().status()).isEqualTo("READY");assertThat(view.source().candleCounts()).containsEntry("1w",1);
        assertThat(service.view(market).candles()).hasSize(3);verifyNoInteractions(client,candles);
    }
    @Test void failureAfterCachedSuccessDoesNotReuseOldScoresAndRespectsRetry() throws Exception {
        cache(snapshot(true,false,clock.instant().minusSeconds(700)));
        when(client.listings(market.provider())).thenThrow(new java.io.IOException("fixture unavailable"));create(true);
        var view=settled();
        assertThat(view.source().status()).isEqualTo("SOURCE_UNAVAILABLE");assertThat(view.candles()).isEmpty();
        assertThat(view.source().candleCounts()).containsEntry("4h",1);service.view(market);verify(client,times(1)).listings(market.provider());
    }
    @Test void delistingAndCautionBlockRuleCandleRequests() throws Exception {
        when(client.listings(market.provider())).thenReturn(new WatchlistMarketClient.Listings(Set.of(),clock.instant(),List.of(),Set.of()));
        create(true);assertThat(settled().source().status()).isEqualTo("NOT_LISTED");verifyNoInteractions(candles);
        service.close();clock.at=clock.at.plusSeconds(301);
        when(client.listings(market.provider())).thenReturn(new WatchlistMarketClient.Listings(Set.of(market.symbol()),clock.instant(),List.of(market),Set.of(market.symbol())));
        create(true);assertThat(settled().source().status()).isEqualTo("CAUTION");verifyNoInteractions(candles);
    }
    @Test void successfulRecoveryFetchesOnlyExactMarketAndPersistsSeparateCache() throws Exception {
        when(client.listings(market.provider())).thenReturn(new WatchlistMarketClient.Listings(Set.of(market.symbol()),clock.instant(),List.of(market),Set.of()));
        for(var tf:AltRuleHistoryService.FRAMES)when(candles.ruleBars(market.provider(),market.symbol(),tf,clock.instant())).thenReturn(snapshot(true,false,clock.instant()).candles().get(tf.code()));
        create(true);var view=settled();
        assertThat(view.source().status()).isEqualTo("READY");assertThat(view.candles()).hasSize(3);
        for(var tf:AltRuleHistoryService.FRAMES)verify(candles).ruleBars(market.provider(),market.symbol(),tf,clock.instant());
        verify(jdbc).update(eq("INSERT INTO watchlist_market_cache(market_key,payload_json,stored_at) VALUES (?,?,?)"),eq("RULES:"+market.key()),anyString(),any());
    }
    @Test void wrongMarketCacheAndObsoleteListingNeverBecomeReady() throws Exception {
        var wrong=snapshot(true,false,clock.instant());
        cache(new AltRuleHistoryService.Snapshot("UPBIT:KRW-SOL",true,false,wrong.fetchedAt(),wrong.listingCheckedAt(),wrong.candles()));
        when(client.listings(market.provider())).thenReturn(new WatchlistMarketClient.Listings(Set.of(market.symbol()),clock.instant().minusSeconds(1900),List.of(market),Set.of()));
        create(true);var view=settled();
        assertThat(view.source().status()).isEqualTo("SOURCE_UNAVAILABLE");assertThat(view.candles()).isEmpty();verifyNoInteractions(candles);
    }
}
