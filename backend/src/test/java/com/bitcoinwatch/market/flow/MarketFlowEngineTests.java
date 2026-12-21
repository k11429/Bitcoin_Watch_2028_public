package com.bitcoinwatch.market.flow;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class MarketFlowEngineTests {
    static final Instant AT=Instant.parse("2026-09-23T00:02:00Z");
    final MarketFlowEngine engine=new MarketFlowEngine();
    static MarketFlowEngine.Inputs empty(){return new MarketFlowEngine.Inputs(AT,"test",null,null,Map.of(),List.of());}
    static TrendStateResult.TimeframeEvidence frame(String tf,String state,Instant received) {
        return new TrendStateResult.TimeframeEvidence(tf,50,Instant.parse("2026-09-22T23:59:59.999Z"),received,new BigDecimal("80000"),250,0,"READY",state,60,100,List.of(),List.of());
    }
    static TrendStateResult trend(String daily,Instant received){return new TrendStateResult(AT,"trend-v2.1","CLOSED_ONLY","UPTREND",60,"READY",100,"test",List.of(frame("4h","UPTREND",received),frame("1d",daily,received)));}
    static DerivativesContext.ProviderContext provider(String id,String basis,Instant received,BigDecimal oiChange){
        var m=new DerivativesContext.Metrics(AT.minusSeconds(3720),AT.minusSeconds(120),new BigDecimal("88000"),new BigDecimal("10000"),new BigDecimal("880000000"),
                BigDecimal.TEN,oiChange,AT.minusSeconds(120),new BigDecimal("0.01"),new BigDecimal("8"),new BigDecimal("0.01"));
        return new DerivativesContext.ProviderContext(id,"BTCUSDT","READY","NO_STRONG_PATTERN",received,received,"https://fapi.binance.com",basis,m,List.of(),List.of(),"NO_STRONG_PATTERN","READY","READY",List.of());
    }
    static MarketFlowEngine.Inputs input(DerivativesContext.ProviderContext...ps){return new MarketFlowEngine.Inputs(AT,"test",trend("UPTREND",AT),new DerivativesContext(AT,"derivatives-v1.1","MIXED","READY",100,"test",List.of(ps)),Map.of(),List.of());}
    @Test void missingNeverMeansNeutralSafeOrNoSupply(){var r=engine.evaluate(empty());assertThat(r.state()).isEqualTo("INSUFFICIENT_DATA");assertThat(r.supplyPressure()).isEqualTo("UNKNOWN");assertThat(r.flowDriver()).isEqualTo("UNKNOWN");assertThat(r.usableEvidence()).isZero();assertThat(r.totalEvidence()).isEqualTo(13);assertThat(r.candidates()).allMatch(c->c.status().equals("UNKNOWN"));}
    @Test void sameInputHasExactlySameResult(){assertThat(engine.evaluate(input())).isEqualTo(engine.evaluate(input()));}
    @Test void priceRiseDoesNotManufactureOiGrowth(){var r=engine.evaluate(input(provider("BINANCE_FUTURES","BINANCE_REPORTED_BTC",AT,BigDecimal.ZERO)));assertThat(evidence(r,"BINANCE_FUTURES_OI").changePercent()).isZero();assertThat(r.flowDriver()).isEqualTo("UNKNOWN");}
    @Test void bybitAlreadyNormalizedIsNotHalvedAgain(){var r=engine.evaluate(input(provider("BYBIT","BYBIT_BOTH_SIDES_DIVIDED_BY_TWO",AT,BigDecimal.ONE)));assertThat(evidence(r,"BYBIT_OI").value()).isEqualByComparingTo("10000");assertThat(evidence(r,"BYBIT_OI").usable()).isTrue();}
    @Test void unverifiedBasisCannotBeStitchedButFundingRemainsIndependent(){var r=engine.evaluate(input(provider("BYBIT","UNKNOWN",AT,BigDecimal.ONE)));assertThat(evidence(r,"BYBIT_OI").usable()).isFalse();assertThat(evidence(r,"BYBIT_SETTLED").usable()).isTrue();}
    @Test void duplicateProviderDoesNotInflateCoverage(){var p=provider("BYBIT","BYBIT_SINGLE_SIDE",AT,BigDecimal.ONE);var r=engine.evaluate(input(p,p));assertThat(evidence(r,"BYBIT_OI").usable()).isFalse();}
    @Test void futureAndStaleReceiptsAreExcluded(){for(Instant received:List.of(AT.plusSeconds(1),AT.minusSeconds(181)))assertThat(evidence(engine.evaluate(input(provider("BINANCE_FUTURES","BINANCE_REPORTED_BTC",received,BigDecimal.ONE))),"BINANCE_FUTURES_OI").usable()).isFalse();}
    @Test void opposingPriceTimeframesRemainMixed(){var r=engine.evaluate(new MarketFlowEngine.Inputs(AT,"test",trend("DOWNTREND",AT),null,Map.of(),List.of()));assertThat(r.priceStructure()).isEqualTo("MIXED");assertThat(r.state()).isEqualTo("INSUFFICIENT_DATA");}
    @Test void futurePriceReceiptCannotProduceDirection(){var r=engine.evaluate(new MarketFlowEngine.Inputs(AT,"test",trend("UPTREND",AT.plusSeconds(1)),null,Map.of(),List.of()));assertThat(r.priceStructure()).isEqualTo("UNKNOWN");}
    @Test void predictedRateUsesPercentNotDecimalAndNeverBecomesSettlement(){var q=new FundingQuote("BYBIT",AT,AT,"https://api.bybit.com",new BigDecimal("0.0001"),AT.plusSeconds(3600),480);var r=engine.evaluate(new MarketFlowEngine.Inputs(AT,"test",null,null,Map.of("BYBIT",new FundingQuoteStore.State(q,AT,"SUCCESS")),List.of()));assertThat(evidence(r,"BYBIT_QUOTE").value()).isEqualByComparingTo("0.01");assertThat(evidence(r,"BYBIT_SETTLED").value()).isNull();assertThat(r.includedInScores()).isFalse();}
    @Test void failedQuoteCannotReuseOldGoodValue(){var q=new FundingQuote("BYBIT",AT,AT,"https://api.bybit.com",BigDecimal.ZERO,AT.plusSeconds(3600),480);var r=engine.evaluate(new MarketFlowEngine.Inputs(AT,"test",null,null,Map.of("BYBIT",new FundingQuoteStore.State(q,AT,"SOURCE_ERROR")),List.of()));assertThat(evidence(r,"BYBIT_QUOTE").usable()).isFalse();}
    @Test void missingLiquidationsNeverCreatesShortCovering(){var r=engine.evaluate(input(provider("BINANCE_FUTURES","BINANCE_REPORTED_BTC",AT,new BigDecimal("-5"))));assertThat(r.candidates().stream().filter(c->c.code().equals("SHORT_COVERING_CANDIDATE")).findFirst().orElseThrow().status()).isEqualTo("UNKNOWN");}
    @Test void closeRecordRequiresActualCurrentFourHourClose(){var slot=Instant.parse("2026-09-23T00:00:00Z");assertThat(MarketFlowService.canRecordClose(slot,engine.evaluate(input()))).isTrue();assertThat(MarketFlowService.canRecordClose(slot.minusSeconds(14400),engine.evaluate(input()))).isFalse();assertThat(MarketFlowService.canRecordClose(slot,engine.evaluate(empty()))).isFalse();}
    static MarketFlowEngine.Evidence evidence(MarketFlowEngine.Assessment r,String id){return r.evidence().stream().filter(e->e.id().equals(id)).findFirst().orElseThrow();}
}
