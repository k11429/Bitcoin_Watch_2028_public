package com.bitcoinwatch.analysis.timing;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RangeReboundEngineTests {
    static final Instant AT=Instant.parse("2026-09-14T04:31:00Z");
    static final CandleTimeframe TF=CandleTimeframe.HOUR_4;
    private final RangeReboundEngine engine=new RangeReboundEngine();
    static BigDecimal d(String v){return new BigDecimal(v);}
    static List<TimingEngine.Bar> fixture(CandleTimeframe tf){
        var bars=new ArrayList<TimingEngine.Bar>();Instant through=tf.floorOpenTime(AT),start=through;
        for(int i=0;i<62;i++)start=tf.previousOpenTime(start);
        int[] cycle={100,102,104,102,100,98,96,98,100,100};
        for(int i=0;i<62;i++){
            BigDecimal close=BigDecimal.valueOf(cycle[i%10]);Instant end=tf.nextOpenTime(start);
            bars.add(new TimingEngine.Bar(new PriceBar(start,close,close.add(BigDecimal.ONE),close.subtract(BigDecimal.ONE),close,d("10")),end,end,true));start=end;
        }
        replace(bars,60,"95","95.5","94.5","95");replace(bars,61,"95","96.5","94.8","96");return bars;
    }
    static void replace(List<TimingEngine.Bar> bars,int index,String open,String high,String low,String close){
        var b=bars.get(index);bars.set(index,new TimingEngine.Bar(new PriceBar(b.prices().openTime(),d(open),d(high),d(low),d(close),b.prices().volume()),b.closeTime(),b.receivedAt(),b.closed()));
    }
    static List<TimingEngine.Bar> scaled(List<TimingEngine.Bar> bars,String factor){return bars.stream().map(b->{var p=b.prices();var f=d(factor);return new TimingEngine.Bar(new PriceBar(p.openTime(),p.open().multiply(f),p.high().multiply(f),p.low().multiply(f),p.close().multiply(f),p.volume()),b.closeTime(),b.receivedAt(),b.closed());}).toList();}
    private RangeReboundEngine.Result run(List<TimingEngine.Bar> bars){return engine.evaluate("BINANCE_SPOT:TESTUSDT",TF,bars,AT);}
    @Test void sixtyTwoBarsQualifyWithoutMa200OrHigherTimeframe(){
        var r=run(fixture(TF));assertThat(r.quality()).isEqualTo("READY");assertThat(r.state()).isEqualTo("BUY_REVIEW");
        assertThat(r.checks()).hasSize(7).allMatch(RangeReboundEngine.Check::passed);assertThat(r.blockers()).isEmpty();
        assertThat(r.metrics().center()).isEqualByComparingTo("100");assertThat(r.metrics().normalizedSlope()).isZero();
        assertThat(r.metrics().efficiencyRatio()).isZero();assertThat(r.metrics().rangeCrossings()).isGreaterThanOrEqualTo(4);
        assertThat(r.metrics().roomRiskRatio()).isGreaterThanOrEqualTo(BigDecimal.ONE);assertThat(r.inputHash()).hasSize(64);
    }
    @Test void sixtyOneBarsAreHeldWithNoFabricatedMetrics(){
        var r=run(fixture(TF).subList(1,62));assertHeld(r);assertThat(r.blockers()).anyMatch(s->s.contains("62"));
    }
    @Test void populationBandsAndWilderAtrUseOnlyTheFixedSixtyBarBasis(){
        var r=run(fixture(TF));var deviation=d("4.8").sqrt(MathContext.DECIMAL128);
        assertThat(r.metrics().lower()).isEqualByComparingTo(d("100").subtract(deviation.multiply(d("2"),MathContext.DECIMAL128),MathContext.DECIMAL128));
        assertThat(r.metrics().upper()).isEqualByComparingTo(d("100").add(deviation.multiply(d("2"),MathContext.DECIMAL128),MathContext.DECIMAL128));
        assertThat(r.metrics().atr()).isCloseTo(d("2.793367491814126"),within(d("0.000000000001")));
    }
    @Test void reentryAtExactLowerBandAndTrueRangeAtLimitAreInclusive(){
        var b=fixture(TF);var basis=run(b).metrics();String lower=basis.lower().toPlainString();
        replace(b,61,lower,basis.lower().add(d("0.5")).toPlainString(),"95.5",lower);assertThat(run(b).state()).isEqualTo("BUY_REVIEW");
        // Preserve the exact sum when constructing the boundary: rounding it first can put TR just above the limit.
        b=fixture(TF);var high=d("95").add(basis.atr().multiply(d("2.5"),MathContext.DECIMAL128));
        replace(b,61,"95",high.toPlainString(),"95","96");assertThat(run(b).state()).isEqualTo("BUY_REVIEW");
        replace(b,61,"95",high.add(d("0.00000001")).toPlainString(),"95","96");assertThat(run(b).state()).isEqualTo("RANGE_BREAK");
    }
    @Test void currentAndPreviousCandlesCannotMoveFrozenBandBoxOrAtr(){
        var b=fixture(TF);var before=run(b);replace(b,60,"90","150","80","91");replace(b,61,"91","99","85","98");var after=run(b);
        assertThat(after.metrics().center()).isEqualTo(before.metrics().center());assertThat(after.metrics().lower()).isEqualTo(before.metrics().lower());
        assertThat(after.metrics().upper()).isEqualTo(before.metrics().upper());assertThat(after.metrics().atr()).isEqualTo(before.metrics().atr());
        assertThat(after.metrics().boxLow()).isEqualTo(before.metrics().boxLow());assertThat(after.metrics().boxHigh()).isEqualTo(before.metrics().boxHigh());
        assertThat(after.state()).isEqualTo("RANGE_BREAK");
    }
    @Test void bandTouchAndSingleFallDoNotBecomeBuy(){
        var touch=fixture(TF);replace(touch,60,"96","97","95.8","96");assertThat(run(touch).state()).isEqualTo("WAIT");
        var falling=fixture(TF);replace(falling,61,"95","95.5","94","94.5");assertThat(run(falling).state()).isNotEqualTo("BUY_REVIEW");
    }
    @Test void recoveringToCenterIsNotANewEntry(){var b=fixture(TF);replace(b,61,"98","100.2","97.8","100");assertThat(run(b).state()).isEqualTo("WAIT");}
    @Test void insufficientDistanceOrNonpositiveInvalidationBlocksEntry(){
        var b=fixture(TF);replace(b,60,"95","95.5","90","95");var r=run(b);assertThat(r.state()).isEqualTo("WAIT");
        assertThat(r.checks().stream().filter(c->c.id().equals("room-risk")).findFirst().orElseThrow().passed()).isFalse();
        replace(b,60,"95","95.5","0.1","95");r=run(b);assertThat(r.metrics().invalidation()).isNegative();assertThat(r.metrics().roomRiskRatio()).isZero();assertThat(r.state()).isEqualTo("WAIT");
    }
    @ParameterizedTest @ValueSource(strings={"PRICE","TRUE_RANGE"})
    void priceRangeOrTrueRangeBreakStopsNewEntries(String cause){var b=fixture(TF);if(cause.equals("PRICE"))replace(b,61,"96","110","95","109");else replace(b,61,"95","110","94","96");assertThat(run(b).state()).isEqualTo("RANGE_BREAK");}
    @ParameterizedTest @ValueSource(strings={"1","0.01"})
    void strongOrGentleMonotonicMovementIsNotABox(String step){
        var b=fixture(TF);for(int i=0;i<60;i++){var price=d("100").add(d(step).multiply(BigDecimal.valueOf(i)));replace(b,i,price.toPlainString(),price.add(BigDecimal.ONE).toPlainString(),price.subtract(BigDecimal.ONE).toPlainString(),price.toPlainString());}
        var r=run(b);assertThat(r.state()).isEqualTo("NOT_APPLICABLE");assertThat(r.metrics().efficiencyRatio()).isEqualByComparingTo("1");assertThat(r.metrics().rangeCrossings()).isLessThan(4);
    }
    @Test void equalToMeanMaintainsPreviousCrossingSide(){
        var b=fixture(TF);var r=run(b);assertThat(r.metrics().rangeCrossings()).isEqualTo(11);
    }
    @Test void futureOpenAndFutureReceivedCandlesDoNotChangePastResult(){
        var b=fixture(TF);var before=run(b);Instant end=TF.floorOpenTime(AT);var future=new TimingEngine.Bar(new PriceBar(end,d("1"),d("999"),d("1"),d("999"),d("1")),TF.nextOpenTime(end),AT,true);
        b.add(future);assertThat(run(b)).isEqualTo(before);b.removeLast();b.add(new TimingEngine.Bar(future.prices(),future.closeTime(),AT,false));assertThat(run(b)).isEqualTo(before);
        b.removeLast();var last=b.removeLast();b.add(new TimingEngine.Bar(last.prices(),last.closeTime(),AT.plusSeconds(1),true));assertHeld(run(b));
    }
    @ParameterizedTest @ValueSource(strings={"GAP","DUPLICATE","UTC","OHLC","VOLUME","RECEIVED"})
    void malformedRequiredTailIsHeld(String issue){
        var b=fixture(TF);var old=b.get(30);var p=old.prices();
        switch(issue){
            case "GAP"->b.remove(30);case "DUPLICATE"->b.add(old);
            case "UTC"->b.set(30,new TimingEngine.Bar(new PriceBar(p.openTime().plusSeconds(1),p.open(),p.high(),p.low(),p.close(),p.volume()),old.closeTime().plusSeconds(1),old.receivedAt(),true));
            case "OHLC"->replace(b,30,"100","99","90","100");
            case "VOLUME"->b.set(30,new TimingEngine.Bar(new PriceBar(p.openTime(),p.open(),p.high(),p.low(),p.close(),d("-1")),old.closeTime(),old.receivedAt(),true));
            case "RECEIVED"->b.set(30,new TimingEngine.Bar(p,old.closeTime(),p.openTime().minusSeconds(1),true));
        }assertHeld(run(b));
    }
    @Test void staleDataIsHeldAfterCloseReconciliationGrace(){assertHeld(engine.evaluate("UPBIT:KRW-SOL",TF,fixture(TF),AT.plusSeconds(14400)));}
    @ParameterizedTest @ValueSource(strings={"0","1"})
    void zeroAtrOrZeroPopulationDeviationIsHeld(String spread){
        var b=fixture(TF);for(int i=0;i<60;i++)replace(b,i,"100",d("100").add(d(spread)).toPlainString(),d("100").subtract(d(spread)).toPlainString(),"100");assertHeld(run(b));
    }
    @ParameterizedTest @ValueSource(strings={"0.000001","0.000000000000000000000000000001","10000"})
    void priceDenominationPreservesEveryDecisionAndReturnsOriginalPrices(String factor){
        var b=fixture(TF);var original=run(b);var small=run(scaled(b,factor));assertThat(small.quality()).isEqualTo("READY");assertThat(small.state()).isEqualTo(original.state());
        assertThat(small.checks().stream().map(RangeReboundEngine.Check::passed).toList()).isEqualTo(original.checks().stream().map(RangeReboundEngine.Check::passed).toList());
        assertThat(small.metrics().price()).isEqualByComparingTo(original.metrics().price().multiply(d(factor)));
        assertThat(small.metrics().center()).isEqualByComparingTo(original.metrics().center().multiply(d(factor)));assertThat(small.inputHash()).isNotEqualTo(original.inputHash());
    }
    @ParameterizedTest @ValueSource(strings={"4h","1d","1w"})
    void supportedFramesOnlyNeedTheirOwnSixtyTwoBars(String code){var tf=CandleTimeframe.fromCode(code);assertThat(engine.evaluate("UPBIT:KRW-SOL",tf,fixture(tf),AT).state()).isEqualTo("BUY_REVIEW");}
    @Test void earlierUnusedHistoryDoesNotForceTwoHundredBarsOrMoveFrozenBasis(){
        var b=fixture(TF);var first=b.getFirst();b.addFirst(new TimingEngine.Bar(new PriceBar(TF.previousOpenTime(first.prices().openTime()),d("999"),d("999"),d("999"),d("999"),d("0")),first.prices().openTime(),first.prices().openTime(),true));assertThat(run(b)).isEqualTo(run(fixture(TF)));
    }
    private static void assertHeld(RangeReboundEngine.Result r){assertThat(r.quality()).isEqualTo("HELD");assertThat(r.state()).isEqualTo("HELD");assertThat(r.metrics()).isNull();assertThat(r.checks()).isEmpty();assertThat(r.blockers()).isNotEmpty();}
}
