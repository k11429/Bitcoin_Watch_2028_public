package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import static com.bitcoinwatch.analysis.backtest.BacktestEngineTests.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import org.junit.jupiter.api.Test;

class BacktestRegimeAnalysisTests {
    static List<TimingEngine.Bar> prices(int size, boolean up) {
        var bars = new ArrayList<TimingEngine.Bar>();
        for (int i = 0; i < size; i++) bars.add(bar(Instant.parse("2025-01-01T00:00:00Z").plusSeconds(i * 86400L),24,""+(up?100+i:500-i)));
        return bars;
    }
    @Test void fixedClassifierHasExactWarmupDirectionAndEqualityBoundaries() {
        var rising=prices(70,true); var falling=prices(70,false);
        assertThat(BacktestRegimeAnalysis.classify(rising,63).state()).isEqualTo("UNKNOWN");
        assertThat(BacktestRegimeAnalysis.classify(rising,64).state()).isEqualTo("UP");
        assertThat(BacktestRegimeAnalysis.classify(falling,64).state()).isEqualTo("DOWN");
        var flat=rising.stream().map(b->bar(b.prices().openTime(),24,"100")).toList();
        assertThat(BacktestRegimeAnalysis.classify(flat,64).state()).isEqualTo("MIXED");
        rising.set(64,bar(rising.get(64).prices().openTime(),24,"120"));
        assertThat(BacktestRegimeAnalysis.classify(rising,64).state()).isEqualTo("MIXED");
    }
    @Test void futurePricesDoNotRewriteEarlierClassification() {
        var bars=prices(80,true); var before=BacktestRegimeAnalysis.classify(bars,65);
        for(int i=66;i<bars.size();i++)bars.set(i,bar(bars.get(i).prices().openTime(),24,"99999"));
        assertThat(BacktestRegimeAnalysis.classify(bars,65)).isEqualTo(before);
        assertThat(before.evidence().asOf()).isEqualTo(bars.get(66).prices().openTime());
    }
    @Test void commonTimelineAndContributionsReconcileWithActualEquityIncludingCashAndCosts() {
        var bars=prices(100,true);
        for(int i=75;i<100;i++)bars.set(i,bar(bars.get(i).prices().openTime(),24,""+(220-i)));
        var signals=new ArrayList<>(Collections.nCopies(100,new BacktestEngine.Signal("WAIT",50,"x")));
        signals.set(64,new BacktestEngine.Signal("BUY_REVIEW",70,"x"));
        signals.set(85,new BacktestEngine.Signal("REDUCE_REVIEW",20,"x"));
        var strategies=List.of(BacktestEngine.simulate("timing","timing",bars,signals,64,d("0.05"),d("0.02")),
                BacktestEngine.simulate("hold","hold",bars,signals,64,d("0.05"),d("0.02")));
        var a=BacktestRegimeAnalysis.analyze("1d",bars,64,strategies);
        assertThat(a.segments()).hasSizeGreaterThan(1);
        assertThat(a.segments().getFirst().from()).isEqualTo(bars.get(65).prices().openTime());
        assertThat(a.segments().getLast().through()).isEqualTo(bars.getLast().closeTime());
        for(int i=1;i<a.segments().size();i++){
            assertThat(a.segments().get(i).from()).isEqualTo(a.segments().get(i-1).through());
            assertThat(a.segments().get(i).startIndex()).isEqualTo(a.segments().get(i-1).endIndex());
        }
        for(int i=0;i<strategies.size();i++){
            var groups=a.strategies().get(i).groups();var original=strategies.get(i);
            assertThat(groups.stream().mapToInt(BacktestRegimeAnalysis.Group::bars).sum()).isEqualTo(35);
            assertThat(groups.stream().mapToDouble(BacktestRegimeAnalysis.Group::contributionPp).sum()).isCloseTo(original.returnPercent(),within(1e-8));
            assertThat(groups.stream().mapToInt(BacktestRegimeAnalysis.Group::entries).sum()).isEqualTo(original.entries());
            assertThat(groups.stream().mapToInt(BacktestRegimeAnalysis.Group::completedTrades).sum()).isEqualTo(original.completedTrades());
            assertThat(groups.stream().mapToInt(BacktestRegimeAnalysis.Group::heldBars).sum()/35.0*100).isCloseTo(original.exposurePercent(),within(1e-8));
        }
        // One trade entered while rising can generate PnL in several regimes, but is counted as one entry cohort.
        var timing=a.strategies().getFirst().groups();
        assertThat(timing.getFirst().entries()).isEqualTo(1);
        assertThat(timing.stream().filter(g->g.contributionPp()!=0).count()).isGreaterThan(1);
        assertThat(a.strategies().getLast().groups().stream().mapToInt(BacktestRegimeAnalysis.Group::openTrades).sum()).isEqualTo(1);
    }
    @Test void noEntriesAndUnknownPeriodsAreNotInventedWinsOrNeutralRegimes() {
        var bars=simple(); var s=BacktestEngine.simulate("timing","timing",bars,signals("WAIT","WAIT","WAIT","WAIT"),0,d("0"),d("0"));
        var groups=BacktestRegimeAnalysis.analyze("1d",bars,0,List.of(s)).strategies().getFirst().groups();
        assertThat(groups.getFirst().assessment()).isEqualTo("NO_PERIOD");
        var unknown=groups.getLast();
        assertThat(unknown.bars()).isEqualTo(3);assertThat(unknown.entries()).isZero();
        assertThat(unknown.assessment()).isEqualTo("NO_ENTRY");assertThat(unknown.winRate()).isNull();
        assertThat(unknown.contributionPp()).isZero();
    }
    @Test void engineReturnsAdditiveAnalysisAndHeldReportsHaveNone() {
        var request=request("1d");var at=Instant.parse("2026-09-12T00:01:00Z");
        var r=engine().run(request,historical(),at);
        assertThat(r.regimeAnalysis().version()).isEqualTo(BacktestRegimeAnalysis.VERSION);
        assertThat(r.regimeAnalysis().strategies()).hasSize(4);
        assertThat(engine().run(request,java.util.Map.of(),at).regimeAnalysis()).isNull();
    }
}
