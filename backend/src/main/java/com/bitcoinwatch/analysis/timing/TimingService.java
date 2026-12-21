package com.bitcoinwatch.analysis.timing;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleQueryService;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import com.bitcoinwatch.watchlist.WatchlistCatalog;

@Service
public class TimingService {
    private final CandleQueryService candles;private final TrendStateEngine trend;private final TimingEngine timing;private final Clock clock;
    public TimingService(CandleQueryService candles,TrendStateEngine trend,TimingEngine timing,Clock marketDataClock){this.candles=candles;this.trend=trend;this.timing=timing;this.clock=marketDataClock;}
    public record Application(String scope,String policyVersion,List<String> notes){}
    public record Feed(String ruleVersion,String validationStatus,Instant asOf,String provider,String symbol,TrendStateResult trendState,List<TimingEngine.Result> periods,
            Long accountId,Application application,AltRuleHistoryService.Source source,List<RangeReboundEngine.Result> rangePeriods){
        public Feed(String ruleVersion,String validationStatus,Instant asOf,String provider,String symbol,TrendStateResult trendState,List<TimingEngine.Result> periods){
            this(ruleVersion,validationStatus,asOf,provider,symbol,trendState,periods,null,null,null,null);
        }
        public Feed(String ruleVersion,String validationStatus,Instant asOf,String provider,String symbol,TrendStateResult trendState,List<TimingEngine.Result> periods,
                Long accountId,Application application,AltRuleHistoryService.Source source){
            this(ruleVersion,validationStatus,asOf,provider,symbol,trendState,periods,accountId,application,source,null);
        }
    }
    public Feed analyze(String provider,String symbol){
        if(!("UPBIT".equals(provider)&&"KRW-BTC".equals(symbol)||"BINANCE_SPOT".equals(provider)&&"BTCUSDT".equals(symbol)))throw new IllegalArgumentException("BTC 원화 또는 USDT 시장만 지원해요.");
        Instant at=clock.instant();Map<String,List<TrendStateEngine.Candle>> series=new LinkedHashMap<>();
        var frames=List.of(CandleTimeframe.HOUR_4,CandleTimeframe.DAY_1,CandleTimeframe.WEEK_1);
        for(var tf:frames)series.put(tf.code(),candles.latest(MarketDataProviderId.valueOf(provider),symbol,tf,251).stream()
                .map(c->new TrendStateEngine.Candle(new PriceBar(c.getOpenTime(),c.getOpenPrice(),c.getHighPrice(),c.getLowPrice(),c.getClosePrice(),c.getBaseVolume()),c.getCloseTime(),c.isClosed(),c.getReceivedAt())).toList());
        return evaluate(provider,symbol,series,series,at,null,null,null);
    }
    public Feed analyzeAlt(WatchlistCatalog.Market market,long accountId,AltRuleHistoryService.View history){
        Map<String,List<TrendStateEngine.Candle>> series=new LinkedHashMap<>();
        if ("READY".equals(history.source().status())) history.candles().forEach((tf,bars)->series.put(tf,bars.stream().map(c->new TrendStateEngine.Candle(
                new PriceBar(c.openTime(),c.openPrice(),c.highPrice(),c.lowPrice(),c.closePrice(),c.baseVolume()),c.closeTime(),c.closed(),c.receivedAt())).toList()));
        Instant at=clock.instant();
        var precision=new AltRulePrecisionGuard(trend,timing).inspect(market.key(),series,at);
        var notes=new ArrayList<>(List.of(
                "관심종목의 가격·거래량에 추세 방향·매매 시점·횡보장 반등 규칙을 독립 적용한 연구용 분석이며, 알트별 성과는 아직 검증하지 않았어요.",
                "매매 시점의 4시간은 같은 종목의 일간 방향, 일간은 같은 종목의 주간 방향, 주간은 자체 방향을 확인해요. 다른 종목이나 BTC 방향으로 부족한 자료를 대신하지 않아요.",
                "BTC 종합 Regime·Funding·온체인 값은 이 세 가격 규칙에 포함하지 않아요. 시장환경·개인 보유량·유동성·스프레드·체결 비용은 별도로 확인해야 해요.",
                "추세는 주기별 최신 연속 마감봉 200개, 시점은 201개가 필요해요. 신생 종목의 주봉과 거래가 없어 빠진 봉은 채워 넣지 않으며, 자료 부족은 0점이나 중립이 아니에요.",
                "횡보장 반등은 해당 주기의 최신 연속 마감봉 62개로 독립 판단해요. MA200·상위 방향을 새 필수 조건으로 요구하거나 별도 0~100 점수를 만들지 않아요.",
                "상장 상태·거래 유의·수집 상태가 정상으로 확인되지 않으면 판단을 보류해요. 알트 백테스트는 규칙 비교 탭에서 별도 장기 이력을 수집해 실행하며, 과거 비교가 종목별 수익성 입증을 뜻하지 않아요.",
                "매우 낮은 가격의 소수점 반올림이 판단을 바꾸는지 가격 단위 확대 참조 계산으로 확인해요. 판단이 달라지는 주기는 정밀도 문제로 보류하며 확대 가격을 실제 가격으로 표시하지 않아요."));
        if (!precision.heldTimeframes().isEmpty()) notes.add("원자료·가격 계산 정밀도 점검으로 추세 방향·매매 시점 판단을 보류한 주기: "
                + String.join(" · ",precision.heldTimeframes().stream().sorted().toList()) + ". 해당 두 규칙의 계산과 상위 방향 참조에서 제외해요. 횡보장 반등은 자체 62봉·정밀도 검증을 별도로 적용해요.");
        if (!"READY".equals(history.source().status())) notes.add("현재 원자료 상태 " + history.source().status() + ": 과거 캐시를 현재 판단으로 사용하지 않고 세 규칙의 판단을 보류해요.");
        var application=new Application("WATCHLIST_ALT","alt-price-rules-v1",List.copyOf(notes));
        var checked=evaluate(market.provider().name(),market.symbol(),precision.series(),series,at,accountId,application,history.source());
        if (precision.heldTimeframes().isEmpty()) return checked;
        // Keep the failed original basis auditable without exposing its unreliable score or prices as a current decision.
        var raw=evaluate(market.provider().name(),market.symbol(),series,series,at,accountId,application,history.source());
        var periods=checked.periods().stream().map(result->{
            if (!precision.heldTimeframes().contains(result.timeframe())) return result;
            var original=raw.periods().stream().filter(r->r.timeframe().equals(result.timeframe())).findFirst().orElseThrow();
            return new TimingEngine.Result(result.ruleVersion(),result.timeframe(),result.asOf(),original.candleThrough(),original.inputHash(),
                    "HELD","HELD","시점 판단 보류",null,null,null,null,result.context(),null,List.of(),
                    List.of(precision.reasons().get(result.timeframe())),result.notes());
        }).toList();
        var horizons=checked.trendState().timeframes().stream().map(result->{
            if (!precision.heldTimeframes().contains(result.timeframe())) return result;
            var original=raw.trendState().timeframes().stream().filter(r->r.timeframe().equals(result.timeframe())).findFirst().orElseThrow();
            return new TrendStateResult.TimeframeEvidence(result.timeframe(),result.weight(),original.asOf(),original.receivedAt(),null,
                    original.candleCount(),original.excludedOpenCandles(),"INSUFFICIENT_DATA","INSUFFICIENT_DATA",null,0,List.of(),
                    List.of(precision.reasons().get(result.timeframe())),result.movement());
        }).toList();
        var state=checked.trendState();
        var guardedTrend=new TrendStateResult(state.asOf(),state.ruleVersion(),state.candlePolicy(),state.state(),state.score(),state.quality(),
                state.coveragePercent(),state.summary(),horizons);
        return new Feed(checked.ruleVersion(),checked.validationStatus(),at,checked.provider(),checked.symbol(),guardedTrend,periods,accountId,application,history.source(),checked.rangePeriods());
    }
    private Feed evaluate(String provider,String symbol,Map<String,List<TrendStateEngine.Candle>> series,Map<String,List<TrendStateEngine.Candle>> rangeSeries,Instant at,
            Long accountId,Application application,AltRuleHistoryService.Source source){
        var frames=List.of(CandleTimeframe.HOUR_4,CandleTimeframe.DAY_1,CandleTimeframe.WEEK_1);
        var state=trend.analyze(series,at);
        var periods=frames.stream().map(tf->{
            String higher=tf==CandleTimeframe.HOUR_4?"1d":"1w";
            var h=state.timeframes().stream().filter(t->t.timeframe().equals(higher)).findFirst().orElseThrow();
            var context=new TimingEngine.Context(higher,h.status(),h.score(),h.asOf());
            var bars=series.getOrDefault(tf.code(),List.of()).stream().map(c->new TimingEngine.Bar(c.bar(),c.closeTime(),c.receivedAt(),c.closed())).toList();
            return timing.evaluate(provider+":"+symbol,tf,bars,context,at);
        }).toList();
        var rangeEngine=new RangeReboundEngine();
        var rangePeriods=frames.stream().map(tf->{
            var bars=rangeSeries.getOrDefault(tf.code(),List.of()).stream()
                    .map(c->new TimingEngine.Bar(c.bar(),c.closeTime(),c.receivedAt(),c.closed())).toList();
            var result=rangeEngine.evaluate(provider+":"+symbol,tf,bars,at);
            if(source==null||"READY".equals(source.status()))return result;
            return new RangeReboundEngine.Result(result.ruleVersion(),result.timeframe(),result.asOf(),result.candleThrough(),result.inputHash(),
                    "HELD","HELD","횡보장 반등 판단 보류",null,List.of(),List.of("원자료 상태 "+source.status()+": 최신 원자료가 정상으로 확인될 때까지 횡보장 반등 판단을 보류해요."),result.notes());
        }).toList();
        return new Feed(TimingEngine.VERSION,"RESEARCH_NOT_PROVEN",at,provider,symbol,state,periods,accountId,application,source,rangePeriods);
    }
}
