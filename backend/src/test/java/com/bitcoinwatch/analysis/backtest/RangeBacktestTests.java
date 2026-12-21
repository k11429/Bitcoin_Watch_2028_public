package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.bitcoinwatch.analysis.backtest.BacktestEngineTests.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.timing.RangeReboundEngine;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** Execution-contract fixtures, not an attempt to optimize the range thresholds on historical returns. */
class RangeBacktestTests {
    static final Instant AT=Instant.parse("2026-09-12T00:01:00Z");
    static List<TimingEngine.Bar> flat(int size){
        var rows=new ArrayList<TimingEngine.Bar>();
        for(int i=0;i<size;i++)rows.add(bar(Instant.parse("2026-01-01T00:00:00Z").plusSeconds(i*86400L),24,"90"));
        return rows;
    }
    static void prices(List<TimingEngine.Bar> rows,int index,String open,String high,String low,String close){
        var b=rows.get(index);rows.set(index,new TimingEngine.Bar(new PriceBar(b.prices().openTime(),d(open),d(high),d(low),d(close),d("10")),b.closeTime(),b.receivedAt(),true));
    }
    static RangeReboundEngine.Result evidence(String state,String center,String stop){
        var metrics=new RangeReboundEngine.Metrics(d("90"),d("85"),d(center),d("86"),d("114"),d("5"),d("0.02"),d("0.1"),d("80"),d("120"),d("8"),d(stop),d("1"),6);
        boolean held=state.equals("HELD");
        return new RangeReboundEngine.Result(RangeReboundEngine.VERSION,"1d",AT,AT,"range-fixture",held?"HELD":"READY",state,state,
                held?null:metrics,held?List.of():List.of(new RangeReboundEngine.Check("box","박스 조건",true,"고정된 실행 테스트 근거")),held?List.of("자료 보류"):List.of(),List.of());
    }
    static BacktestEngine.Signal signal(String state,String center,String stop){return new BacktestEngine.Signal("WAIT",50,"fixture",null,null,evidence(state,center,stop));}
    static List<BacktestEngine.Signal> rangeSignals(int size){
        var signals=new ArrayList<>(Collections.nCopies(size,signal("WAIT","100","80")));
        signals.set(0,signal("BUY_REVIEW","100","80"));return signals;
    }
    static BacktestEngine.Strategy simulate(List<TimingEngine.Bar> rows,List<BacktestEngine.Signal> signals){return BacktestEngine.simulate("range","횡보장 반등 규칙",rows,signals,0,d("0"),d("0"));}

    @Test void stopDecisionUsesClosedPriceButFillsNextOpenEvenBelowFrozenStop(){
        var rows=flat(4);prices(rows,1,"90","95","78","80");prices(rows,2,"60","95","55","90");
        var signals=rangeSignals(4);signals.set(1,signal("NOT_APPLICABLE","110","70"));
        var result=simulate(rows,signals);var trade=result.trades().getFirst();
        assertThat(trade.exitReason()).isEqualTo("RANGE_STOP");assertThat(trade.exitPrice()).isEqualTo(60);
        assertThat(trade.exitSignalAt()).isEqualTo(rows.get(1).closeTime());assertThat(trade.exitAt()).isEqualTo(rows.get(2).prices().openTime());
        assertThat(trade.analysis().range()).isEqualTo(new BacktestDiagnostics.RangeTrade(RangeReboundEngine.VERSION,d("100"),d("80"),1,10));
        assertThat(trade.analysis().entry().rule()).isEqualTo("range");assertThat(trade.analysis().entry().state()).isEqualTo("BUY_REVIEW");
        assertThat(trade.analysis().exit().state()).isEqualTo("RANGE_STOP");assertThat(result.losses()).isEqualTo(1);
    }
    @Test void targetIsFrozenAndDoesNotPeekAtAnUnfavorableFutureGap(){
        var rows=flat(4);prices(rows,1,"90","105","85","100");prices(rows,2,"70","95","65","90");
        var signals=rangeSignals(4);signals.set(1,signal("RANGE_BREAK","200","20"));
        var trade=simulate(rows,signals).trades().getFirst();
        assertThat(trade.exitReason()).isEqualTo("RANGE_TARGET");assertThat(trade.exitPrice()).isEqualTo(70);
        assertThat(trade.netReturnPercent()).isNegative();assertThat(trade.analysis().range().target()).isEqualByComparingTo("100");
        assertThat(trade.analysis().exit().reasons()).anyMatch(r->r.label().equals("관측 상태")&&r.detail().equals("RANGE_BREAK"));
        assertThat(trade.analysis().exit().metrics()).anyMatch(m->m.label().equals("진입 때 고정한 목표 중심선")&&m.value().compareTo(d("100"))==0);
    }
    @Test void changingBandsAndIntrabarTouchesCannotMoveFrozenReferencesOrTriggerAnExit(){
        var rows=flat(4);prices(rows,1,"90","150","40","90");prices(rows,2,"90","150","40","90");
        var signals=rangeSignals(4);signals.set(1,signal("WAIT","85","95"));signals.set(2,signal("WAIT","85","95"));
        var result=simulate(rows,signals);
        assertThat(result.completedTrades()).isZero();assertThat(result.openPosition()).isTrue();
        assertThat(result.trades().getFirst().analysis().range().holdingBars()).isEqualTo(3);
        assertThat(result.trades().getFirst().analysis().range().target()).isEqualByComparingTo("100");
    }
    @Test void applicableInvalidationsExitAndHeldObservationsDoNotInventAnInvalidation(){
        for(String state:List.of("NOT_APPLICABLE","RANGE_BREAK")){
            var signals=rangeSignals(4);signals.set(1,signal(state,"100","80"));
            assertThat(simulate(flat(4),signals).trades().getFirst().exitReason()).isEqualTo("RANGE_INVALIDATED");
        }
        var signals=rangeSignals(4);signals.set(1,signal("HELD","100","80"));
        assertThat(simulate(flat(4),signals).completedTrades()).isZero();
    }
    @Test void timeoutCountsTenClosedBarsFromTheEntryBarAndFillsTheEleventhOpen(){
        var rows=flat(12);var signals=rangeSignals(12);
        for(int i=1;i<signals.size();i++)signals.set(i,signal("HELD","100","80"));
        var trade=simulate(rows,signals).trades().getFirst();
        assertThat(trade.exitReason()).isEqualTo("RANGE_TIMEOUT");assertThat(trade.exitSignalAt()).isEqualTo(rows.get(10).closeTime());
        assertThat(trade.exitAt()).isEqualTo(rows.get(11).prices().openTime());assertThat(trade.analysis().range().holdingBars()).isEqualTo(10);
        assertThat(trade.analysis().exit().blockers()).contains("자료 보류");
    }
    @Test void exitPriorityIsStopThenTargetThenInvalidationThenTimeout(){
        var invalid=signal("NOT_APPLICABLE","100","80");var held=signal("HELD","100","80");
        assertThat(BacktestEngine.rangeExitReason(invalid,d("80"),d("100"),d("80"),10)).isEqualTo("RANGE_STOP");
        assertThat(BacktestEngine.rangeExitReason(invalid,d("100"),d("100"),d("80"),10)).isEqualTo("RANGE_TARGET");
        assertThat(BacktestEngine.rangeExitReason(invalid,d("90"),d("100"),d("80"),10)).isEqualTo("RANGE_INVALIDATED");
        assertThat(BacktestEngine.rangeExitReason(held,d("90"),d("100"),d("80"),10)).isEqualTo("RANGE_TIMEOUT");
        assertThat(BacktestEngine.rangeExitReason(held,d("80"),d("100"),d("80"),1)).isEqualTo("RANGE_STOP");
        assertThat(BacktestEngine.rangeExitReason(held,d("90"),d("100"),d("80"),9)).isNull();
    }
    @Test void noNextOpenMeansLastBarTargetIsOnlyAnOpenValuation(){
        var rows=flat(3);prices(rows,2,"90","115","85","110");
        var result=simulate(rows,rangeSignals(3));var trade=result.trades().getFirst();
        assertThat(result.completedTrades()).isZero();assertThat(result.openPosition()).isTrue();assertThat(result.winRate()).isNull();
        assertThat(trade.exitReason()).isEqualTo("OPEN");assertThat(trade.exitAt()).isNull();assertThat(trade.analysis().exit()).isNull();
        assertThat(trade.analysis().range().holdingBars()).isEqualTo(2);
    }
    @Test void heldOrMissingRangeEvidenceCannotReuseTimingBuySignals(){
        var signals=new ArrayList<>(Collections.nCopies(4,new BacktestEngine.Signal("BUY_REVIEW",70,"old-rule")));
        assertThat(simulate(flat(4),signals).entries()).isZero();
        signals.set(0,new BacktestEngine.Signal("BUY_REVIEW",70,"old-rule",null,null,evidence("HELD","100","80")));
        assertThat(simulate(flat(4),signals).entries()).isZero();
    }
    @Test void onlyOnePositionAndNoSameOpenReentryWithNewBuyEvidence(){
        var rows=flat(4);prices(rows,1,"90","105","85","100");
        var signals=rangeSignals(4);signals.set(1,signal("BUY_REVIEW","100","80"));
        var result=simulate(rows,signals);
        assertThat(result.entries()).isEqualTo(1);assertThat(result.completedTrades()).isEqualTo(1);assertThat(result.openPosition()).isFalse();
    }
    @Test void rangeUsesTheSameBothSidedFeesSlippageAndCostAttribution(){
        var rows=flat(4);prices(rows,1,"90","105","85","100");prices(rows,2,"110","115","105","110");
        var result=BacktestEngine.simulate("range","range",rows,rangeSignals(4),0,d("1"),d("1"));
        assertThat(result.returnPercent()).isCloseTo((110*.99*.99/(90*1.01*1.01)-1)*100,within(1e-8));
        var trade=result.trades().getFirst();assertThat(trade.entryPrice()).isEqualTo(90.9);assertThat(trade.exitPrice()).isEqualTo(108.9);
        assertThat(trade.analysis().costImpactPp()).isPositive();
        assertThat(trade.analysis().grossReturnPercent()-trade.analysis().costImpactPp()).isCloseTo(trade.netReturnPercent(),within(1e-9));
    }
    @Test void rangeUsesExistingCommonPeriodAndRegimeAttributionWithoutChangingTimingOutcomes() throws Exception {
        var report=engine().run(request("1d"),historical(),AT);
        assertThat(report.version()).isEqualTo("btc-backtest-v2");assertThat(report.rangeVersion()).isEqualTo(RangeReboundEngine.VERSION);
        assertThat(report.strategies()).extracting(BacktestEngine.Strategy::id).containsExactly("timing","trend","hold","range");
        assertThat(report.evaluationFrom()).isEqualTo(Instant.parse("2026-07-15T00:00:00Z"));assertThat(report.evaluatedBars()).isEqualTo(59);
        var range=report.strategies().getLast();assertThat(range.equity()).hasSize(report.evaluatedBars()+1);
        var contribution=report.regimeAnalysis().strategies().getLast();assertThat(contribution.id()).isEqualTo("range");
        assertThat(contribution.groups().stream().mapToDouble(BacktestRegimeAnalysis.Group::contributionPp).sum()).isCloseTo(range.returnPercent(),within(1e-9));
        var shortData=historical();shortData.put("1d",shortData.get("1d").subList(190,260));
        assertThat(engine().run(request("1d"),shortData,AT).strategies()).isEmpty();
        Path directory=Path.of("target","range-backtest-fixtures");Files.createDirectories(directory);
        Files.writeString(directory.resolve("report-v2.json"),new ObjectMapper().writeValueAsString(report));
    }
    @Test void rangePrecisionFailureAtAnyHistoricalWindowSuppressesAllPartialPerformance(){
        var range=mock(RangeReboundEngine.class);var calls=new AtomicInteger();
        when(range.evaluate(anyString(),any(),anyList(),any())).thenAnswer(invocation->{
            if(calls.incrementAndGet()!=5)return evidence("WAIT","100","80");
            return new RangeReboundEngine.Result(RangeReboundEngine.VERSION,"1d",AT,AT,"bad","HELD","HELD","보류",null,List.of(),List.of("가격 정밀도 확인 실패"),List.of());
        });
        var report=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine(),range).run(request("1d"),historical(),AT);
        assertThat(calls.get()).isEqualTo(5);assertThat(report.status()).isEqualTo("INVALID_DATA");
        assertThat(report.strategies()).isEmpty();assertThat(report.outcomes()).isEmpty();assertThat(report.regimeAnalysis()).isNull();
        assertThat(report.notes().getFirst()).contains("횡보장 반등", "정밀도");
    }
    @Test void virtualRangeTradeFixtureSerializesFrozenReferencesAndCountMetricsForFrontendContract() throws Exception {
        var range=mock(RangeReboundEngine.class);var calls=new AtomicInteger();
        when(range.evaluate(anyString(),any(),anyList(),any())).thenAnswer(invocation->{
            List<TimingEngine.Bar> bars=invocation.getArgument(2);Instant at=invocation.getArgument(3);var price=bars.getLast().prices().close();
            String state=calls.incrementAndGet()==1?"BUY_REVIEW":"WAIT";
            var template=evidence(state,price.add(d("100")).toPlainString(),price.subtract(d("100")).toPlainString());
            return new RangeReboundEngine.Result(template.ruleVersion(),"1d",at,at,template.inputHash(),template.quality(),state,
                    "가상 체결 계약 검사",template.metrics(),template.checks(),template.blockers(),List.of("공개 시장 성과가 아닌 직렬화 검사용 가상 판단이에요."));
        });
        var report=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine(),range).run(request("1d"),historical(),AT);
        var strategy=report.strategies().getLast();assertThat(strategy.completedTrades()).isEqualTo(1);
        var trade=strategy.trades().getFirst();assertThat(trade.exitReason()).isEqualTo("RANGE_TIMEOUT");
        assertThat(trade.analysis().range().holdingBars()).isEqualTo(10);
        assertThat(trade.analysis().exit().metrics()).anyMatch(m->m.unit().equals("COUNT"));
        Path directory=Path.of("target","range-backtest-fixtures");Files.createDirectories(directory);
        Files.writeString(directory.resolve("report-range-trade.json"),new ObjectMapper().writeValueAsString(report));
    }
    @Test void historicalRangeOnlySeesClosedKnownWindowsAndOrdinaryHeldDoesNotEraseOtherStrategies(){
        var range=mock(RangeReboundEngine.class);var calls=new AtomicInteger();
        when(range.evaluate(anyString(),any(),anyList(),any())).thenAnswer(invocation->{
            List<TimingEngine.Bar> bars=invocation.getArgument(2);Instant at=invocation.getArgument(3);
            assertThat(bars).hasSizeBetween(201,250).allMatch(b->!b.closeTime().isAfter(at)&&!b.receivedAt().isAfter(at));
            assertThat(bars.getLast().closeTime()).isEqualTo(at);calls.incrementAndGet();return evidence("HELD","100","80");
        });
        var report=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine(),range).run(request("1d"),historical(),AT);
        assertThat(calls.get()).isEqualTo(59);assertThat(report.status()).isEqualTo("RESEARCH_ONLY");
        assertThat(report.strategies()).hasSize(4);assertThat(report.strategies().getLast().entries()).isZero();
        assertThat(report.notes()).anyMatch(n->n.contains("횡보장 반등 상태별 횟수: {HELD=59}"));
    }
}
