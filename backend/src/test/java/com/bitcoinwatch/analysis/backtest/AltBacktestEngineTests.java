package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AltBacktestEngineTests {
    static final Instant AT=Instant.parse("2026-09-12T00:01:00Z");
    static BacktestEngine.Request alt(){var r=BacktestEngineTests.request("1d");return new BacktestEngine.Request("UPBIT","KRW-ETH",r.timeframe(),r.from(),r.through(),r.feePercent(),r.slippagePercent());}

    @Test void v2AddsProvenanceWhileTheOriginalThreeStrategiesOutcomesAndRegimesRemainByteEquivalent() throws Exception {
        var result=BacktestEngineTests.engine().run(BacktestEngineTests.request("1d"),BacktestEngineTests.historical(),AT);
        // Full structures captured from the compiled v1 engine before any range implementation changes.
        // Normalize only the new null field and the intentional role-based title rename.
        // All numeric, execution, evidence and cost fields must remain identical to the original full-structure golden.
        assertThat(result.strategies()).extracting(BacktestEngine.Strategy::title).containsExactly("매매 시점 규칙","추세 방향 규칙","단순 보유","횡보장 반등 규칙");
        assertThat(sha(result.strategies().subList(0,3).toString().replace(", range=null]","]")
                .replace("title=매매 시점 규칙,","title=새 시점 규칙,").replace("title=추세 방향 규칙,","title=기존 추세 비교 규칙,")))
                .isEqualTo("b98cf804ff31bfc8bad2f120a0880b90a2dd1c8b95e2b18b1f2415ca3bf977a8");
        assertThat(sha(result.outcomes().toString())).isEqualTo("7c747be1a0b114b118b6bfb265bf86c45dc7d37656fa374b78d33b6ec9bd3124");
        var regime=result.regimeAnalysis();
        var originalRegime=new BacktestRegimeAnalysis.Analysis(regime.version(),regime.classifier(),regime.timeframe(),regime.averageBars(),regime.slopeBars(),regime.segments(),regime.strategies().subList(0,3));
        assertThat(sha(originalRegime.toString())).isEqualTo("d5bd75c2210412b787463a4dea33cfd27a93352882f4f8449ada6d09d2a0b94b");
        assertThat(result.version()).isEqualTo("btc-backtest-v2");assertThat(result.rangeVersion()).isEqualTo("range-rebound-v1");
        assertThat(result.inputHash()).isNotEqualTo("229f13d3a9e97b15fc8e00535b1c7c76703874438240983bffcfbe45d990b7f2");
        assertThat(result.evaluationFrom()).isEqualTo(Instant.parse("2026-07-15T00:00:00Z"));
        assertThat(result.evaluationThrough()).isEqualTo(Instant.parse("2026-09-12T00:00:00Z"));
        assertThat(result.evaluatedBars()).isEqualTo(59);assertThat(result.heldSignals()).isZero();
    }
    @Test void identicalNormalPricePathHasIdenticalPerformanceButMarketSpecificProvenance(){
        var input=BacktestEngineTests.historical();
        var btc=BacktestEngineTests.engine().run(BacktestEngineTests.request("1d"),input,AT);
        var eth=BacktestEngineTests.engine().run(alt(),input,AT);
        assertThat(eth.status()).isEqualTo("RESEARCH_ONLY");assertThat(eth.strategies()).hasSize(4);
        assertThat(eth.inputHash()).isNotEqualTo(btc.inputHash());
        assertThat(eth.coverage()).isEqualTo(btc.coverage());
        assertThat(eth.evaluationFrom()).isEqualTo(btc.evaluationFrom());
        assertThat(eth.evaluationThrough()).isEqualTo(btc.evaluationThrough());
        assertThat(eth.evaluatedBars()).isEqualTo(btc.evaluatedBars());
        for(int index=0;index<4;index++){
            var a=btc.strategies().get(index);var b=eth.strategies().get(index);
            assertThat(b.returnPercent()).isEqualTo(a.returnPercent());assertThat(b.maxDrawdownPercent()).isEqualTo(a.maxDrawdownPercent());
            assertThat(b.equity()).isEqualTo(a.equity());assertThat(b.entries()).isEqualTo(a.entries());
            assertThat(b.wins()).isEqualTo(a.wins());assertThat(b.losses()).isEqualTo(a.losses());
        }
        assertThat(eth.notes()).anyMatch(note->note.contains("선택한 알트 자체"));
    }
    @Test void youngAltWith118WeeklyCandlesProducesNoPerformanceInsteadOfBtcSubstitution(){
        var input=BacktestEngineTests.historical();input.put("1w",input.get("1w").subList(132,250));
        var report=BacktestEngineTests.engine().run(alt(),input,AT);
        assertThat(report.status()).isEqualTo("INSUFFICIENT_DATA");assertThat(report.strategies()).isEmpty();
        assertThat(report.coverage().stream().filter(c->c.timeframe().equals("1w")).findFirst().orElseThrow().candles()).isEqualTo(118);
    }
    @Test void historicalPrecisionCheckCoversOldWindowsRatherThanOnlyTheFinal250Candles(){
        var input=BacktestEngineTests.historical();var daily=new ArrayList<TimingEngine.Bar>();
        Instant end=Instant.parse("2026-09-12T00:00:00Z");
        for(int index=0;index<600;index++){
            var b=BacktestEngineTests.bar(end.minusSeconds((600L-index)*86400),24,Integer.toString(1000+index%20));
            daily.add(index<300?scale(b,new BigDecimal("0.0000000000000001")):b);
        }
        input.put("1d",daily);
        assertThat(daily.subList(350,600)).allMatch(b->b.prices().close().compareTo(BigDecimal.ONE)>0);
        var report=BacktestEngineTests.engine().run(alt(),input,AT);
        assertThat(report.status()).isEqualTo("INVALID_DATA");assertThat(report.strategies()).isEmpty();
        assertThat(report.notes().getFirst()).contains("정밀도 검증 실패");
    }
    @Test void referenceCalculationsOnlyReceiveCandlesClosedByTheirHistoricalDecisionTime(){
        var timing=spy(new TimingEngine(new TechnicalIndicatorEngine()));var calls=new AtomicInteger();
        doAnswer(invocation->{
            List<TimingEngine.Bar> bars=invocation.getArgument(2);TimingEngine.Context context=invocation.getArgument(3);Instant at=invocation.getArgument(4);
            assertThat(bars).allMatch(b->!b.closeTime().isAfter(at)&&!b.receivedAt().isAfter(at));
            if(context!=null&&context.candleThrough()!=null)assertThat(context.candleThrough()).isBeforeOrEqualTo(at);
            calls.incrementAndGet();return invocation.callRealMethod();
        }).when(timing).evaluate(anyString(),any(),anyList(),any(),any());
        var report=new BacktestEngine(timing,new TrendStateEngine()).run(alt(),BacktestEngineTests.historical(),AT);
        assertThat(report.status()).isEqualTo("RESEARCH_ONLY");assertThat(calls.get()).isGreaterThan(50);
    }
    @Test void unreceivedAndFutureAltCandlesDoNotChangeThePastReport(){
        var input=BacktestEngineTests.historical();var baseline=BacktestEngineTests.engine().run(alt(),input,AT);
        var daily=new ArrayList<>(input.get("1d"));
        daily.add(BacktestEngineTests.bar(Instant.parse("2026-09-12T00:00:00Z"),24,"999999"));
        var old=daily.get(240);daily.add(new TimingEngine.Bar(old.prices(),old.closeTime(),AT.plusSeconds(1),true));
        input.put("1d",daily);
        assertThat(BacktestEngineTests.engine().run(alt(),input,AT)).isEqualTo(baseline);
    }
    private TimingEngine.Bar scale(TimingEngine.Bar bar,BigDecimal factor){
        var p=bar.prices();return new TimingEngine.Bar(new PriceBar(p.openTime(),p.open().multiply(factor),p.high().multiply(factor),p.low().multiply(factor),p.close().multiply(factor),p.volume()),bar.closeTime(),bar.receivedAt(),bar.closed());
    }
    private static String sha(String value) throws Exception {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
}
