package com.bitcoinwatch.analysis.backtest;

import static com.bitcoinwatch.analysis.backtest.BacktestEngineTests.*;
import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import java.time.Instant;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class BacktestDiagnosticsTests {
    @Test void costsReconcileOnIdenticalExecutionsAndCashStartsAtExitOpen() {
        var r=BacktestEngine.simulate("timing","test",simple(),signals("BUY_REVIEW","REDUCE_REVIEW","WAIT","WAIT"),0,d("1"),d("1"));
        var t=r.trades().getFirst();var a=t.analysis();
        assertThat(a.rawEntryPrice()).isEqualTo(200);assertThat(a.rawEndPrice()).isEqualTo(220);
        assertThat(a.grossReturnPercent()).isEqualTo(10);
        assertThat(a.grossReturnPercent()-a.slippageImpactPp()-a.feeImpactPp()).isCloseTo(t.netReturnPercent(),within(1e-9));
        assertThat(a.costImpactPp()).isCloseTo(a.slippageImpactPp()+a.feeImpactPp(),within(1e-9));
        assertThat(a.contributionPp()).isCloseTo(r.returnPercent(),within(1e-9));
        assertThat(a.holdingSeconds()).isEqualTo(86400);
        var cash=r.analysis().cashIntervals().getFirst();
        assertThat(cash.from()).isEqualTo(t.exitAt());assertThat(cash.through()).isEqualTo(simple().getLast().closeTime());
        assertThat(cash.priceChangePercent()).isEqualTo(10);
    }

    @Test void multipleTradesCompoundAndContributionsUseInitialCapital() {
        var bars=new ArrayList<>(simple());var last=bars.getLast();
        bars.add(bar(last.closeTime(),24,"300"));bars.add(bar(last.closeTime().plusSeconds(86400),24,"250"));
        var r=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","REDUCE_REVIEW","BUY_REVIEW","REDUCE_REVIEW","WAIT","WAIT"),0,d("1"),d("1"));
        assertThat(r.analysis().grossReturnPercent()).isCloseTo((220.0/200*300/242-1)*100,within(1e-9));
        assertThat(r.trades().stream().mapToDouble(t->t.analysis().contributionPp()).sum()).isCloseTo(r.returnPercent(),within(1e-9));
        assertThat(r.analysis().grossReturnPercent()-r.analysis().costImpactPp()).isCloseTo(r.returnPercent(),within(1e-9));
        assertThat(r.analysis().cashIntervals()).hasSize(2);
        assertThat(r.analysis().cashIntervals().get(0).ending()).isEqualTo("ENTRY");
        assertThat(r.analysis().cashIntervals().get(1).priceChangePercent()).isLessThan(0);
        assertThat(r.trades().get(1).analysis().startingEquity()).isEqualTo(r.trades().getFirst().analysis().endingEquity());
    }

    @Test void neverEnteredIsOneWholeCashIntervalAndHoldIsOpenValuationOnly() {
        var empty=BacktestEngine.simulate("timing","test",simple(),signals("WAIT","WAIT","WAIT","WAIT"),0,d("1"),d("1"));
        assertThat(empty.analysis().grossReturnPercent()).isZero();assertThat(empty.analysis().costImpactPp()).isZero();
        assertThat(empty.analysis().cashIntervals()).hasSize(1);
        assertThat(empty.analysis().cashIntervals().getFirst().priceChangePercent()).isEqualTo(21);
        var hold=BacktestEngine.simulate("hold","test",simple(),signals("WAIT","WAIT","WAIT","WAIT"),0,d("1"),d("1"));
        assertThat(hold.analysis().cashIntervals()).isEmpty();assertThat(hold.completedTrades()).isZero();
        var t=hold.trades().getFirst();assertThat(t.exitAt()).isNull();assertThat(t.analysis().exit()).isNull();
        assertThat(t.analysis().valuedAt()).isEqualTo(simple().getLast().closeTime());
        assertThat(t.analysis().rawEndPrice()).isEqualTo(242);assertThat(t.analysis().holdingSeconds()).isEqualTo(3*86400);
        assertThat(t.analysis().entry().state()).isEqualTo("HOLD");
    }

    @Test void negativeGapAfterProfitSignalIsStillLossAndDiagnosticsDoNotRechooseTrades() {
        var bars=new ArrayList<>(simple());var b=bars.get(1);
        bars.set(1,new TimingEngine.Bar(new com.bitcoinwatch.analysis.PriceBar(b.prices().openTime(),d("200"),d("225"),d("195"),d("220"),d("10")),b.closeTime(),b.receivedAt(),true));
        bars.set(2,bar(bars.get(2).prices().openTime(),24,"190"));
        var r=BacktestEngine.simulate("timing","test",bars,signals("BUY_REVIEW","PROFIT_REVIEW","WAIT","WAIT"),0,d("1"),d("1"));
        assertThat(r.losses()).isEqualTo(1);assertThat(r.trades().getFirst().analysis().exit().state()).isEqualTo("PROFIT_REVIEW");
        assertThat(r.trades().getFirst().analysis().grossReturnPercent()).isEqualTo(-5);
    }

    @Test void realReplayCarriesOnlyEvidenceAvailableAtTheDecisionAndPreservesSource() {
        var source=historical();var before=source.toString();
        var r=engine().run(request("1d"),source,Instant.parse("2026-09-12T00:01:00Z"));
        var trend=r.strategies().get(1);
        assertThat(trend.trades()).isNotEmpty();
        for(var s:r.strategies())for(var t:s.trades()) {
            assertThat(t.analysis().entry().candleThrough()).isEqualTo(t.signalAt());
            assertThat(t.analysis().valuedAt()).isAfterOrEqualTo(t.entryAt());
            if(s.id().equals("trend"))assertThat(t.analysis().entry().reasons()).isNotEmpty();
            if(t.closed())assertThat(t.analysis().exit().candleThrough()).isEqualTo(t.exitSignalAt());
        }
        assertThat(source.toString()).isEqualTo(before);
    }
}
