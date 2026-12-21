package com.bitcoinwatch.analysis.backtest;
import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.*;
import com.bitcoinwatch.analysis.timing.*;
import com.bitcoinwatch.analysis.structure.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
class BacktestEngineTests {
    static BigDecimal d(String s){return new BigDecimal(s);}
    static TimingEngine.Bar bar(Instant open,int hours,String price){var p=d(price);return new TimingEngine.Bar(new PriceBar(open,p,p.add(d("5")),p.subtract(d("5")),p,d("10")),open.plusSeconds(hours*3600L),open.plusSeconds(hours*3600L),true);}
    static List<TimingEngine.Bar> simple(){Instant at=Instant.parse("2026-01-01T00:00:00Z");return List.of(bar(at,24,"100"),bar(at.plusSeconds(86400),24,"200"),bar(at.plusSeconds(172800),24,"220"),bar(at.plusSeconds(259200),24,"242"));}
    static List<BacktestEngine.Signal> signals(String...values){return Arrays.stream(values).map(s->new BacktestEngine.Signal(s,s.equals("BUY_REVIEW")?70:s.equals("REDUCE_REVIEW")?20:50,"x")).toList();}
    static BacktestEngine.Request request(String tf){return new BacktestEngine.Request("UPBIT","KRW-BTC",tf,LocalDate.of(2025,1,1),LocalDate.of(2026,9,11),d("0.05"),d("0.02"));}
    @Test void signalCloseUsesNextOpenAndFinalPositionIsNotAnExtraWin(){
        var r=BacktestEngine.simulate("timing","test",simple(),signals("BUY_REVIEW","WAIT","WAIT","WAIT"),0,d("0"),d("0"));
        assertThat(r.trades().getFirst().entryPrice()).isEqualTo(200);
        assertThat(r.returnPercent()).isCloseTo(21,within(0.000001));
        assertThat(r.completedTrades()).isZero();assertThat(r.winRate()).isNull();assertThat(r.openPosition()).isTrue();
    }
    @Test void bothSidesFeesAndAdverseSlippageReduceNetReturns(){
        var bars=simple();var signals=signals("BUY_REVIEW","REDUCE_REVIEW","WAIT","WAIT");
        var free=BacktestEngine.simulate("timing","test",bars,signals,0,d("0"),d("0"));
        var paid=BacktestEngine.simulate("timing","test",bars,signals,0,d("1"),d("1"));
        assertThat(free.returnPercent()).isCloseTo(10,within(.000001));
        assertThat(paid.returnPercent()).isCloseTo((220*.99*.99/(200*1.01*1.01)-1)*100,within(.000001));
        assertThat(paid.completedTrades()).isEqualTo(1);assertThat(paid.wins()).isEqualTo(1);
        assertThat(paid.trades().getFirst().exitAt()).isEqualTo(bars.get(2).prices().openTime());
        var legacy=BacktestEngine.simulate("trend","test",bars,signals,0,d("0"),d("0"));
        assertThat(legacy.trades().getFirst().exitReason()).isEqualTo("TREND_BELOW_40");
    }
    @Test void profitOnlyExitDoesNotPretendAnUnprofitableLotIsAProfit(){
        var bars=new ArrayList<>(simple());bars.set(2,bar(bars.get(2).prices().openTime(),24,"190"));
        var r=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","PROFIT_REVIEW","WAIT","WAIT"),0,d("0"),d("0"));
        assertThat(r.completedTrades()).isZero();assertThat(r.openPosition()).isTrue();
        var loss=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","REDUCE_REVIEW","WAIT","WAIT"),0,d("0"),d("0"));
        assertThat(loss.losses()).isEqualTo(1);assertThat(loss.winRate()).isZero();assertThat(loss.maxDrawdownPercent()).isCloseTo(5,within(.000001));
    }
    @Test void profitOrderDoesNotLookAheadToAvoidAnUnfavorableGap(){
        var bars=new ArrayList<>(simple());var b=bars.get(1);
        bars.set(1,new TimingEngine.Bar(new PriceBar(b.prices().openTime(),d("200"),d("225"),d("195"),d("220"),d("10")),b.closeTime(),b.receivedAt(),true));
        bars.set(2,bar(bars.get(2).prices().openTime(),24,"190"));
        var r=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","PROFIT_REVIEW","WAIT","WAIT"),0,d("0"),d("0"));
        assertThat(r.losses()).isEqualTo(1);assertThat(r.trades().getFirst().exitPrice()).isEqualTo(190);
        assertThat(r.openPosition()).isFalse();
    }
    @Test void recurringDecimalQuantityDoesNotTurnBreakevenIntoALoss(){
        var bars=simple().stream().map(b->bar(b.prices().openTime(),24,"300")).toList();
        var r=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","REDUCE_REVIEW","WAIT","WAIT"),0,d("0"),d("0"));
        assertThat(r.breakevens()).isEqualTo(1);assertThat(r.wins()).isZero();assertThat(r.losses()).isZero();
    }
    @Test void noTradesAreNotZeroPercentWinProbability(){
        var r=BacktestEngine.simulate("timing","test",simple(),signals("WAIT","WAIT","WAIT","WAIT"),0,d("0.05"),d("0.02"));
        assertThat(r.returnPercent()).isZero();assertThat(r.completedTrades()).isZero();assertThat(r.winRate()).isNull();assertThat(r.exposurePercent()).isZero();
    }
    @Test void outcomesExcludeOverlapsAndIncompleteFutures(){
        var bars=new ArrayList<TimingEngine.Bar>();var sig=new ArrayList<BacktestEngine.Signal>();
        for(int i=0;i<12;i++){bars.add(bar(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(i*86400L),24,"100"));sig.add(new BacktestEngine.Signal("BUY_REVIEW",70,"x"));}
        var r=BacktestEngine.outcome(7,bars,sig,0,request("1d"));
        assertThat(r.completed()).isEqualTo(1);assertThat(r.skippedOverlap()).isEqualTo(6);assertThat(r.unfinished()).isEqualTo(4);
        assertThat(r.eligibleSignals()).isEqualTo(r.completed()+r.skippedOverlap()+r.unfinished());
        assertThat(r.profitable()).isZero();assertThat(r.assessment()).isEqualTo("SMALL_SAMPLE");
    }
    static Map<String,List<TimingEngine.Bar>> historical(){
        var result=new HashMap<String,List<TimingEngine.Bar>>();
        for(var spec:List.of(new Object[]{"1d",24,260,Instant.parse("2026-09-12T00:00:00Z")},new Object[]{"1w",168,250,Instant.parse("2026-09-07T00:00:00Z")})){
            String tf=(String)spec[0];int hours=(int)spec[1],n=(int)spec[2];Instant end=(Instant)spec[3];var rows=new ArrayList<TimingEngine.Bar>();
            for(int i=0;i<n;i++){double price=100+i*.2+Math.sin(i*.6)*3;rows.add(bar(end.minusSeconds((n-i)*hours*3600L),hours,String.format(Locale.ROOT,"%.6f",price)));}
            result.put(tf,rows);
        }return result;
    }
    static BacktestEngine engine(){return new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine());}
    @Test void futureDataCannotChangePastReportOrInputFingerprint(){
        var data=historical();Instant at=Instant.parse("2026-09-12T00:01:00Z");
        var before=engine().run(request("1d"),data,at);
        var changed=new ArrayList<>(data.get("1d"));changed.add(bar(Instant.parse("2026-09-12T00:00:00Z"),24,"9999"));data.put("1d",changed);
        var after=engine().run(request("1d"),data,at);
        assertThat(after).isEqualTo(before);assertThat(before.strategies()).hasSize(4);
    }
    @Test void historicalPricesAreReplayedButSourceReceiptTimesRemainInProvenance(){
        var data=historical();Instant at=Instant.parse("2026-09-12T00:01:00Z");
        data.replaceAll((k,rows)->rows.stream().map(b->new TimingEngine.Bar(b.prices(),b.closeTime(),at,true)).toList());
        var result=engine().run(request("1d"),data,at);
        assertThat(result.status()).isEqualTo("RESEARCH_ONLY");assertThat(result.evaluatedBars()).isPositive();
        assertThat(result.notes().getFirst()).contains("실시간 검증이 아니");
    }
    @Test void missingDuplicateOrInvalidPricesCannotLookLikeAProfitableCompleteBacktest(){
        var data=historical();var changed=new ArrayList<>(data.get("1d"));changed.remove(230);data.put("1d",changed);
        var result=engine().run(request("1d"),data,Instant.parse("2026-09-12T00:01:00Z"));
        assertThat(result.status()).isEqualTo("INVALID_DATA");assertThat(result.strategies()).isEmpty();
        assertThat(BacktestEngine.valid(List.of(simple().getFirst(),simple().getFirst()),com.bitcoinwatch.market.candle.CandleTimeframe.DAY_1)).isFalse();
    }
    @Test void missingHigherWarmupDoesNotFabricateContext(){
        var data=historical();data.put("1w",data.get("1w").subList(220,250));
        assertThat(engine().run(request("1d"),data,Instant.parse("2026-09-12T00:01:00Z")).status()).isEqualTo("INSUFFICIENT_DATA");
    }
    @Test void futureDatesUnsupportedMarketsAndInvalidCostsAreRejected(){
        Instant at=Instant.parse("2026-09-12T00:00:00Z");
        assertThatThrownBy(()->new BacktestEngine.Request("UPBIT","ETHUSDT","1d",LocalDate.of(2025,1,1),LocalDate.of(2026,9,11),d("0"),d("0")).validate(at)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new BacktestEngine.Request("UPBIT","KRW-BTC","1d",LocalDate.of(2025,1,1),LocalDate.of(2027,1,1),d("0"),d("0")).validate(at)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new BacktestEngine.Request("UPBIT","KRW-BTC","1d",LocalDate.of(2025,1,1),LocalDate.of(2026,9,11),d("-1"),d("0")).validate(at)).isInstanceOf(IllegalArgumentException.class);
    }
}
