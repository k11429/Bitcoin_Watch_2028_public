package com.bitcoinwatch.analysis.timing;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.*;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class TimingEngineTests {
    static final Instant AT=Instant.parse("2026-09-12T04:01:00Z"),THROUGH=AT.minusSeconds(60);
    static BigDecimal d(String v){return new BigDecimal(v);}
    static List<TimingEngine.Bar> bars(){
        var result=new ArrayList<TimingEngine.Bar>();
        for(int i=0;i<220;i++){
            Instant open=THROUGH.minusSeconds((220L-i)*14400);
            result.add(new TimingEngine.Bar(new PriceBar(open,d("100"),d("110"),d("90"),d("100"),d("10")),open.plusSeconds(14400),open.plusSeconds(14400),true));
        }
        return result;
    }
    static void candle(List<TimingEngine.Bar> bars,int index,String open,String high,String low,String close,String volume){
        var old=bars.get(index);bars.set(index,new TimingEngine.Bar(new PriceBar(old.prices().openTime(),d(open),d(high),d(low),d(close),d(volume)),old.closeTime(),old.receivedAt(),true));
    }
    static TechnicalIndicators ta(String rsi,String hist,String ema){
        return new TechnicalIndicators(d("100"),d("100"),d("100"),d("100"),d(ema),d("100"),d(rsi),d("1"),d("1"),d(hist),d("10"),d("100"),d("120"),d("80"),d("10"),d("10"));
    }
    static TimingEngine.Context context(int score){return new TimingEngine.Context("1d","READY",score,Instant.parse("2026-09-12T00:00:00Z"));}
    TimingEngine mocked(TechnicalIndicators current,TechnicalIndicators previous){
        var indicators=mock(TechnicalIndicatorEngine.class);when(indicators.calculate(anyList())).thenReturn(current,previous);return new TimingEngine(indicators);
    }
    TimingEngine.Result run(TimingEngine engine,List<TimingEngine.Bar> bars,TimingEngine.Context context){return engine.evaluate("UPBIT:KRW-BTC",CandleTimeframe.HOUR_4,bars,context,AT);}
    @Test void reboundWithLocationConfirmationMomentumAndVolumeCanQualify(){
        var b=bars();candle(b,218,"99","101","95","99","10");candle(b,219,"99","106","98","105","15");
        var r=run(mocked(ta("55","2","100"),ta("45","1","100")),b,context(70));
        assertThat(r.state()).isEqualTo("BUY_REVIEW");assertThat(r.entryScore()).isGreaterThanOrEqualTo(70);
        assertThat(r.score()).isNotEqualTo(70);assertThat(r.blockers()).isEmpty();
    }
    @Test void strongDirectionAndOverboughtAloneDoNotBecomeBuyOrAutomaticSell(){
        var b=bars();candle(b,219,"120","133","120","132","20");
        var r=run(mocked(ta("80","3","100"),ta("78","2","100")),b,context(90));
        assertThat(r.state()).isEqualTo("CHASE_WAIT");assertThat(r.entryScore()).isLessThan(70);assertThat(r.exitScore()).isZero();
    }
    @Test void oversoldWhileFallingDoesNotBecomeABuy(){
        var b=bars();candle(b,218,"99","100","94","95","10");candle(b,219,"95","96","90","91","10");
        var r=run(mocked(ta("20","-3","100"),ta("25","-2","100")),b,context(20));
        assertThat(r.state()).isNotEqualTo("BUY_REVIEW");assertThat(r.blockers()).anyMatch(s->s.contains("하락 방향"));
    }
    @Test void confirmedBreakdownShowsReductionEvenWhenHigherContextIsMissing(){
        var b=bars();candle(b,219,"100","101","84","85","20");
        var r=run(mocked(ta("35","-2","100"),ta("45","-1","100")),b,null);
        assertThat(r.state()).isEqualTo("REDUCE_REVIEW");assertThat(r.exitScore()).isGreaterThanOrEqualTo(60);assertThat(r.score()).isLessThan(50);
    }
    @Test void overboughtReversalCanFlagProfitReviewWithoutKnowingAccountPnl(){
        var b=bars();candle(b,218,"108","115","106","110","10");candle(b,219,"110","116","103","104","10");
        var r=run(mocked(ta("65","1","105"),ta("75","2","105")),b,context(80));
        assertThat(r.state()).isEqualTo("PROFIT_REVIEW");assertThat(r.title()).contains("이익 중인");
    }
    @Test void insufficientGappedFutureAndStaleDataCannotProduceScores(){
        var engine=new TimingEngine(new TechnicalIndicatorEngine());
        assertThat(run(engine,bars().subList(0,200),context(70)).score()).isNull();
        var gap=bars();gap.remove(100);assertThat(run(engine,gap,context(70)).quality()).isEqualTo("HELD");
        var old=bars().subList(0,218);assertThat(run(engine,old,context(70)).score()).isNull();
        var future=bars();var end=future.removeLast();future.add(new TimingEngine.Bar(end.prices(),end.closeTime(),AT.plusSeconds(1),true));
        // The previous close remains usable within the explicitly allowed reconciliation grace.
        assertThat(run(engine,future,context(70))).isEqualTo(run(engine,bars().subList(0,219),context(70)));
        assertThat(engine.evaluate("UPBIT:KRW-BTC",CandleTimeframe.HOUR_4,future,context(70),THROUGH.plusSeconds(181)).score()).isNotNull();
        var neverObserved=future.removeLast();
        future.add(new TimingEngine.Bar(neverObserved.prices(),neverObserved.closeTime(),THROUGH.plusSeconds(1000),true));
        assertThat(engine.evaluate("UPBIT:KRW-BTC",CandleTimeframe.HOUR_4,future,context(70),THROUGH.plusSeconds(181)).score()).isNull();
    }
    @Test void appendingUnknownFutureOrOpenBarsDoesNotChangePastResult(){
        var engine=new TimingEngine(new TechnicalIndicatorEngine());var b=bars();var before=run(engine,b,context(70));
        b.add(new TimingEngine.Bar(new PriceBar(THROUGH,d("100"),d("999"),d("1"),d("888"),d("10")),THROUGH.plusSeconds(14400),AT,true));
        assertThat(run(engine,b,context(70))).isEqualTo(before);
        b.removeLast();b.add(new TimingEngine.Bar(new PriceBar(THROUGH,d("100"),d("999"),d("1"),d("888"),d("10")),THROUGH.plusSeconds(14400),AT,false));
        assertThat(run(engine,b,context(70))).isEqualTo(before);
    }
    @Test void unknownOrStaleHigherTrendCapsEntryButDoesNotFabricateNeutralInput(){
        var b=bars();candle(b,218,"99","101","95","99","10");candle(b,219,"99","106","98","105","15");
        for(var c:List.of(new TimingEngine.Context("1w","READY",70,THROUGH),new TimingEngine.Context("1d","READY",70,THROUGH.minusSeconds(86400*2)))){
            var r=run(mocked(ta("55","2","100"),ta("45","1","100")),b,c);
            assertThat(r.rawEntryScore()).isGreaterThanOrEqualTo(70);assertThat(r.entryScore()).isLessThan(70);assertThat(r.state()).isNotEqualTo("BUY_REVIEW");
        }
    }
    @Test void invalidOhlcAndZeroVolumeHoldAndNeitherIsZeroProbability(){
        var b=bars();candle(b,219,"100","95","90","100","10");
        assertThat(run(new TimingEngine(new TechnicalIndicatorEngine()),b,context(70)).score()).isNull();
        b=bars();for(int i=0;i<b.size();i++)candle(b,i,"100","110","90","100","0");
        assertThat(run(new TimingEngine(new TechnicalIndicatorEngine()),b,context(70)).entryScore()).isNull();
    }
}
