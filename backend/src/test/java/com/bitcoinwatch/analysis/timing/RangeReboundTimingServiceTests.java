package com.bitcoinwatch.analysis.timing;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.*;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RangeReboundTimingServiceTests {
    private TimingService service(){return new TimingService(mock(CandleQueryService.class),new TrendStateEngine(),new TimingEngine(new TechnicalIndicatorEngine()),Clock.fixed(RangeReboundEngineTests.AT,ZoneOffset.UTC));}
    private AltRuleHistoryService.View history(String status,boolean tiny){
        var history=new LinkedHashMap<String,List<CandleData>>();var counts=new LinkedHashMap<String,Integer>();
        for(var tf:List.of(CandleTimeframe.HOUR_4,CandleTimeframe.DAY_1,CandleTimeframe.WEEK_1)){
            var bars=RangeReboundEngineTests.fixture(tf);if(tiny)bars=RangeReboundEngineTests.scaled(bars,"0.000000000000000000000000000001");
            history.put(tf.code(),bars.stream().map(b->{var p=b.prices();return new CandleData(MarketDataProviderId.BINANCE_SPOT,"SOLUSDT",tf,p.openTime(),b.closeTime(),p.open(),p.high(),p.low(),p.close(),p.volume(),BigDecimal.ZERO,true,CandleSource.REST,b.closeTime(),b.receivedAt());}).toList());counts.put(tf.code(),bars.size());
        }
        return new AltRuleHistoryService.View(new AltRuleHistoryService.Source(status,false,RangeReboundEngineTests.AT,null,counts),history);
    }
    @Test void shortAltHistoryCanShowRangeWhileExistingRulesStayHeld(){
        var feed=service().analyzeAlt(WatchlistCatalog.find("BINANCE_SPOT","SOLUSDT"),12L,history("READY",false));
        assertThat(feed.periods()).allMatch(r->r.quality().equals("HELD"));assertThat(feed.trendState().score()).isNull();
        assertThat(feed.rangePeriods()).hasSize(3).allMatch(r->r.state().equals("BUY_REVIEW"));assertThat(feed.accountId()).isEqualTo(12L);
    }
    @Test void extremeLowPriceDoesNotMakeRangeDependOnOldFixedDecimalMaRules(){
        var feed=service().analyzeAlt(WatchlistCatalog.find("BINANCE_SPOT","SOLUSDT"),12L,history("READY",true));
        assertThat(feed.periods()).allMatch(r->r.quality().equals("HELD"));assertThat(feed.rangePeriods()).allMatch(r->r.state().equals("BUY_REVIEW"));
        assertThat(feed.rangePeriods().getFirst().metrics().price()).isEqualByComparingTo("0.000000000000000000000000000096");
    }
    @ParameterizedTest @ValueSource(strings={"LOADING","DISABLED","SOURCE_UNAVAILABLE","STALE","NOT_LISTED","CAUTION","BUSY"})
    void nonReadySourceNeverReusesAvailableRangeSnapshot(String status){
        var feed=service().analyzeAlt(WatchlistCatalog.find("BINANCE_SPOT","SOLUSDT"),12L,history(status,false));
        assertThat(feed.rangePeriods()).hasSize(3).allSatisfy(r->{assertThat(r.state()).isEqualTo("HELD");assertThat(r.metrics()).isNull();assertThat(r.checks()).isEmpty();assertThat(r.blockers()).anyMatch(b->b.contains(status));});
    }
    @Test void oldSevenAndTenArgumentFeedConstructorsRemainCompatible(){
        var a=new TimingService.Feed("v","RESEARCH",RangeReboundEngineTests.AT,"BINANCE_SPOT","BTCUSDT",null,List.of());
        var b=new TimingService.Feed("v","RESEARCH",RangeReboundEngineTests.AT,"BINANCE_SPOT","BTCUSDT",null,List.of(),12L,null,null);
        assertThat(a.rangePeriods()).isNull();assertThat(b.rangePeriods()).isNull();
    }
}
