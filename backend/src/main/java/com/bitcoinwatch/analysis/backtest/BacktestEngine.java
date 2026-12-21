package com.bitcoinwatch.analysis.backtest;

import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.analysis.timing.RangeReboundEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

/** Retrospective OHLCV simulation. Live receipt times are preserved in the source hash, not backdated in storage. */
@Component
public class BacktestEngine {
    public static final String VERSION="btc-backtest-v2";
    private static final MathContext MC=MathContext.DECIMAL128;
    private static final BigDecimal ONE=BigDecimal.ONE,HUNDRED=new BigDecimal("100");
    private final TimingEngine timing;
    private final TrendStateEngine trend;
    private final RangeReboundEngine range;
    public BacktestEngine(TimingEngine timing,TrendStateEngine trend){this(timing,trend,new RangeReboundEngine());}
    @Autowired
    public BacktestEngine(TimingEngine timing,TrendStateEngine trend,RangeReboundEngine range){this.timing=timing;this.trend=trend;this.range=range;}
    public record Request(String provider,String symbol,String timeframe,LocalDate from,LocalDate through,BigDecimal feePercent,BigDecimal slippagePercent){
        public WatchlistCatalog.Market market(){return WatchlistCatalog.find(provider,symbol);}
        public boolean isAlt(){return !("UPBIT".equals(provider)&&"KRW-BTC".equals(symbol)||"BINANCE_SPOT".equals(provider)&&"BTCUSDT".equals(symbol));}
        public void validate(Instant now){
            market();
            if(!Set.of("4h","1d","1w").contains(timeframe==null?"":timeframe)||from==null||through==null
                ||from.isBefore(LocalDate.of(2017,1,1))||through.isBefore(from)||through.isAfter(now.atZone(ZoneOffset.UTC).toLocalDate())
                ||from.plusYears(10).isBefore(through)||feePercent==null||slippagePercent==null
                ||feePercent.signum()<0||feePercent.compareTo(ONE)>0||slippagePercent.signum()<0||slippagePercent.compareTo(ONE)>0
                ||feePercent.scale()>4||slippagePercent.scale()>4)throw new IllegalArgumentException("현물 시장·지원 주기·2017년 이후 과거 기간과 편도 비용 0~1%를 확인해 주세요.");
        }
    }
    public record Signal(String state,Integer trendScore,String inputHash,TimingEngine.Result timingEvidence,TrendStateResult.TimeframeEvidence trendEvidence,
            RangeReboundEngine.Result rangeEvidence){
        public Signal(String state,Integer trendScore,String inputHash){this(state,trendScore,inputHash,null,null,null);}
        public Signal(String state,Integer trendScore,String inputHash,TimingEngine.Result timingEvidence,TrendStateResult.TimeframeEvidence trendEvidence){this(state,trendScore,inputHash,timingEvidence,trendEvidence,null);}
    }
    public record Point(Instant at,double value){}
    public record Trade(Instant signalAt,Instant entryAt,Instant exitSignalAt,Instant exitAt,double entryPrice,Double exitPrice,double netReturnPercent,String exitReason,boolean closed,BacktestDiagnostics.TradeAnalysis analysis){}
    public record Strategy(String id,String title,double returnPercent,double maxDrawdownPercent,int entries,int completedTrades,int wins,int losses,int breakevens,
        Double winRate,double exposurePercent,boolean openPosition,double openReturnPercent,List<Trade> trades,List<Point> equity,BacktestDiagnostics.Analysis analysis){}
    public record Outcome(int days,int eligibleSignals,int completed,int profitable,int skippedOverlap,int unfinished,Double observedRate,String assessment){}
    public record Coverage(String timeframe,int candles,Instant from,Instant through){}
    public record Report(String version,String timingVersion,String trendVersion,String inputHash,Instant asOf,Request request,String status,
        Instant evaluationFrom,Instant evaluationThrough,int evaluatedBars,int heldSignals,List<Coverage> coverage,
        List<Strategy> strategies,List<Outcome> outcomes,List<String> notes,BacktestRegimeAnalysis.Analysis regimeAnalysis,String rangeVersion){
        public Report(String version,String timingVersion,String trendVersion,String inputHash,Instant asOf,Request request,String status,
                Instant evaluationFrom,Instant evaluationThrough,int evaluatedBars,int heldSignals,List<Coverage> coverage,
                List<Strategy> strategies,List<Outcome> outcomes,List<String> notes,BacktestRegimeAnalysis.Analysis regimeAnalysis){
            this(version,timingVersion,trendVersion,inputHash,asOf,request,status,evaluationFrom,evaluationThrough,evaluatedBars,heldSignals,coverage,strategies,outcomes,notes,regimeAnalysis,null);
        }
    }
    private static final List<String> NOTES=List.of(
        "마감된 과거 OHLCV의 현재 보관본을 재생해요. 당시 실제 수신 지연·수정 전 값·거시 위험을 복원한 실시간 검증이 아니에요.",
        "201개 이상 준비 봉 뒤 같은 기간·초기 자금 1로 비교해요. 매매용 자금 전액의 현물 진입/청산 모형이며 실제 투자 비중 추천이 아니에요.",
        "봉 마감으로 판단하고 다음 봉 시가에 불리한 슬리피지와 편도 수수료를 반영해요. 실제 지연·호가·최소 주문·세금·이자는 포함하지 않아요.",
        "매매 시점 규칙은 매수 검토에서 진입하고 위험 축소에서 청산해요. 익절 여부는 이미 마감된 신호 봉 가격의 비용 차감 이익으로 결정해요. 다음 봉 갭으로 실제 모의 체결은 손실일 수 있어요.",
        "추세 방향 규칙은 선택 주기 점수 60 이상 진입·40 미만 청산이라는 별도 비교 규칙이에요. 과거 앱의 실제 거래 실적이 아니에요.",
        "최종 보유분은 마지막 종가에 예상 매도 비용을 차감해 평가하고 종료 거래 승률에 포함하지 않아요. 낙폭은 봉 마감 평가액 기준이에요.",
        "7일·30일 결과는 매수 검토 다음 봉 시가→해당 기간 뒤 첫 마감 종가의 비용 차감 수익이에요. 각 기간 안에서 겹치는 표본과 미완성 표본은 제외해요.",
        "승률·관측 비율은 과거 표본의 결과이고 다음 거래의 수익 확률이 아니에요. 30건 미만은 표본 부족으로 표시하며 30건 이상도 신뢰성을 보장하지 않아요.",
        "규칙을 고정한 첫 과거 비교예요. 상승·하락·횡보별 분리, 미사용 기간 검증과 앞으로의 모의 관찰을 마치기 전 성능 우위를 확정하지 않아요.");
    public Report run(Request request,Map<String,List<TimingEngine.Bar>> source,Instant asOf){
        request.validate(asOf);
        Instant end=request.through().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if(end.isAfter(asOf))end=asOf;
        final Instant until=end;
        var input=new TreeMap<String,List<TimingEngine.Bar>>();
        var coverage=new ArrayList<Coverage>();
        for(String tf:List.of(request.timeframe(),request.timeframe().equals("4h")?"1d":"1w").stream().distinct().toList()){
            var rows=source.getOrDefault(tf,List.of()).stream().filter(b->b.closed()&&!b.closeTime().isAfter(until)&&!b.receivedAt().isAfter(asOf))
                .sorted(Comparator.comparing(b->b.prices().openTime())).toList();
            input.put(tf,rows);
            coverage.add(new Coverage(tf,rows.size(),rows.isEmpty()?null:rows.getFirst().prices().openTime(),rows.isEmpty()?null:rows.getLast().closeTime()));
        }
        String hash=hash(VERSION+"|"+TimingEngine.VERSION+"|"+TrendStateEngine.RULE_VERSION+"|"+RangeReboundEngine.VERSION+"|"+request+"|"+input);
        for(var e:input.entrySet())if(!valid(e.getValue(),CandleTimeframe.fromCode(e.getKey())))
            return empty(request,asOf,hash,"INVALID_DATA",coverage,"누락·중복·잘못된 OHLC가 있어 연속 과거 비교를 보류해요.");
        var bars=input.get(request.timeframe());
        if(bars.size()<202)return empty(request,asOf,hash,"INSUFFICIENT_DATA",coverage,"준비 봉 201개와 다음 체결 봉이 필요해요.");
        var retro=new TreeMap<String,List<TrendStateEngine.Candle>>();
        for(var e:input.entrySet())retro.put(e.getKey(),e.getValue().stream().map(b->new TrendStateEngine.Candle(b.prices(),b.closeTime(),true,b.closeTime())).toList());
        String higher=request.timeframe().equals("4h")?"1d":"1w";
        var signals=new ArrayList<Signal>(Collections.nCopies(bars.size(),new Signal("HELD",null,"")));
        var cache=new HashMap<String,TrendStateResult.TimeframeEvidence>();
        var referenceCache=new HashMap<String,PrecisionReference>();
        var states=new HashMap<String,Integer>();
        var rangeStates=new TreeMap<String,Integer>();
        Instant from=request.from().atStartOfDay(ZoneOffset.UTC).toInstant();
        int first=-1,held=0;
        long deadline=System.nanoTime()+Duration.ofMinutes(3).toNanos();
        for(int i=200;i<bars.size()-1;i++){
            if(Thread.currentThread().isInterrupted()||System.nanoTime()>deadline)throw new IllegalStateException("계산 시간 한도를 넘었어요. 기간을 줄여 다시 확인해 주세요.");
            Instant at=bars.get(i).closeTime();
            if(at.isBefore(from))continue;
            var h=evidence(retro.get(higher),higher,at,cache);
            var context=new TimingEngine.Context(higher,h.status(),h.score(),h.asOf());
            var local=bars.subList(Math.max(0,i-249),i+1).stream().map(b->new TimingEngine.Bar(b.prices(),b.closeTime(),b.closeTime(),true)).toList();
            var result=timing.evaluate(request.provider()+":"+request.symbol(),CandleTimeframe.fromCode(request.timeframe()),local,context,at);
            var direction=evidence(retro.get(request.timeframe()),request.timeframe(),at,cache);
            if(request.isAlt()){
                var upperReference=reference(retro.get(higher),higher,at,h,referenceCache);
                var localReference=reference(retro.get(request.timeframe()),request.timeframe(),at,direction,referenceCache);
                if(!sameDirection(h,upperReference.direction())||!sameDirection(direction,localReference.direction()))
                    return empty(request,asOf,hash,"INVALID_DATA",coverage,"가격 계산 정밀도 검증 실패: "+at+" 마감의 추세 방향이 가격 단위 확대 참조 계산과 달라 알트 과거 성과 전체를 보류해요.");
                if(localReference.scaled()){
                    var refContext=new TimingEngine.Context(higher,upperReference.direction().status(),upperReference.direction().score(),upperReference.direction().asOf());
                    var refTiming=timing.evaluate(request.provider()+":"+request.symbol(),CandleTimeframe.fromCode(request.timeframe()),localReference.bars(),refContext,at);
                    if(!sameTiming(result,refTiming))
                        return empty(request,asOf,hash,"INVALID_DATA",coverage,"가격 계산 정밀도 검증 실패: "+at+" 마감의 매매 시점 판단이 가격 단위 확대 참조 계산과 달라 알트 과거 성과 전체를 보류해요.");
                }
            }
            boolean contextReady=context.score()!=null&&context.candleThrough()!=null
                &&!context.candleThrough().isBefore(CandleTimeframe.fromCode(higher).floorOpenTime(at.minusSeconds(1800)));
            if(first<0&&result.score()!=null&&contextReady)first=i;
            if(first<0)continue;
            var rangeResult=range.evaluate(request.provider()+":"+request.symbol(),CandleTimeframe.fromCode(request.timeframe()),local,at);
            if(rangeResult.quality().equals("HELD")&&rangeResult.blockers().stream().anyMatch(reason->reason.contains("정밀도")))
                return empty(request,asOf,hash,"INVALID_DATA",coverage,"횡보장 반등의 가격 계산 정밀도 검증 실패: "+at+" 마감의 판단을 신뢰할 수 없어 공통 과거 성과 전체를 보류해요.");
            signals.set(i,new Signal(result.state(),direction.score(),result.inputHash(),result,direction,rangeResult));
            rangeStates.merge(rangeResult.state(),1,Integer::sum);
            states.merge(result.state(),1,Integer::sum);
            if(result.quality().equals("HELD")||!contextReady)held++;
        }
        if(first<0)return empty(request,asOf,hash,"INSUFFICIENT_DATA",coverage,"요청 기간에 준비 봉과 상위 방향 자료가 함께 확보된 평가 구간이 없어요.");
        var strategies=List.of(simulate("timing","매매 시점 규칙",bars,signals,first,request.feePercent(),request.slippagePercent()),
            simulate("trend","추세 방향 규칙",bars,signals,first,request.feePercent(),request.slippagePercent()),
            simulate("hold","단순 보유",bars,signals,first,request.feePercent(),request.slippagePercent()),
            simulate("range","횡보장 반등 규칙",bars,signals,first,request.feePercent(),request.slippagePercent()));
        var outcomes=List.of(outcome(7,bars,signals,first,request),outcome(30,bars,signals,first,request));
        var notes=notes(request);
        if(bars.get(first).closeTime().isAfter(from))notes.add("자료 또는 준비 구간 부족으로 요청 시작보다 늦게 평가를 시작했어요. 실제 평가 기간을 확인해 주세요.");
        if(held>0)notes.add("평가 중 자료가 부족한 시점 "+held+"개는 새 진입을 보류했어요.");
        notes.add("신호별 횟수: "+new TreeMap<>(states));
        notes.add("횡보장 반등 상태별 횟수: "+rangeStates+". 기존 자료 보류 횟수와 7일·30일 관측 표본은 매매 시점 규칙 기준을 유지해요.");
        return new Report(VERSION,TimingEngine.VERSION,TrendStateEngine.RULE_VERSION,hash,asOf,request,"RESEARCH_ONLY",
            bars.get(first+1).prices().openTime(),bars.getLast().closeTime(),bars.size()-first-1,held,List.copyOf(coverage),strategies,outcomes,List.copyOf(notes),
            BacktestRegimeAnalysis.analyze(request.timeframe(),bars,first,strategies),RangeReboundEngine.VERSION);
    }
    private TrendStateResult.TimeframeEvidence evidence(List<TrendStateEngine.Candle> all,String tf,Instant at,Map<String,TrendStateResult.TimeframeEvidence> cache){
        // Binary upper bound ensures higher-timeframe candles still open at 'at' cannot enter the calculation.
        int low=0,high=all.size();while(low<high){int mid=(low+high)>>>1;if(all.get(mid).closeTime().isAfter(at))high=mid;else low=mid+1;}
        String key=tf;
        Instant last=low==0?null:all.get(low-1).closeTime();
        var existing=cache.get(key);if(existing!=null&&Objects.equals(existing.asOf(),last))return existing;
        var slice=all.subList(Math.max(0,low-250),low);
        var result=trend.analyze(Map.of(tf,slice),at).timeframes().stream().filter(h->h.timeframe().equals(tf)).findFirst().orElseThrow();
        cache.put(key,result);return result;
    }
    private record PrecisionReference(Instant through,boolean scaled,TrendStateResult.TimeframeEvidence direction,List<TimingEngine.Bar> bars){}
    /** The same decimal-unit sensitivity policy as live alt analysis, applied to every historical decision window. */
    private PrecisionReference reference(List<TrendStateEngine.Candle> all,String tf,Instant at,TrendStateResult.TimeframeEvidence original,
            Map<String,PrecisionReference> cache){
        var saved=cache.get(tf);if(saved!=null&&Objects.equals(saved.through(),original.asOf()))return saved;
        int low=0,high=all.size();while(low<high){int mid=(low+high)>>>1;if(all.get(mid).closeTime().isAfter(at))high=mid;else low=mid+1;}
        var slice=all.subList(Math.max(0,low-250),low);
        BigDecimal price=slice.stream().map(c->c.bar().close()).min(BigDecimal::compareTo).orElse(ONE);
        int power=Math.min(100,Math.max(0,4-(price.precision()-price.scale()-1)));
        if(power==0){var result=new PrecisionReference(original.asOf(),false,original,List.of());cache.put(tf,result);return result;}
        var reference=slice.stream().map(c->new TrendStateEngine.Candle(new PriceBar(c.bar().openTime(),
                c.bar().open().scaleByPowerOfTen(power),c.bar().high().scaleByPowerOfTen(power),c.bar().low().scaleByPowerOfTen(power),
                c.bar().close().scaleByPowerOfTen(power),c.bar().volume()),c.closeTime(),true,c.closeTime())).toList();
        var direction=trend.analyze(Map.of(tf,reference),at).timeframes().stream().filter(h->h.timeframe().equals(tf)).findFirst().orElseThrow();
        var result=new PrecisionReference(original.asOf(),true,direction,reference.stream().map(c->new TimingEngine.Bar(c.bar(),c.closeTime(),c.closeTime(),true)).toList());
        cache.put(tf,result);return result;
    }
    private boolean sameDirection(TrendStateResult.TimeframeEvidence a,TrendStateResult.TimeframeEvidence b){
        return Objects.equals(a.score(),b.score())&&a.status().equals(b.status())
                &&a.contributions().stream().map(c->c.id()+":"+c.points()).toList().equals(b.contributions().stream().map(c->c.id()+":"+c.points()).toList());
    }
    private boolean sameTiming(TimingEngine.Result a,TimingEngine.Result b){
        return a.quality().equals(b.quality())&&a.state().equals(b.state())&&Objects.equals(a.score(),b.score())
                &&Objects.equals(a.entryScore(),b.entryScore())&&Objects.equals(a.exitScore(),b.exitScore())&&Objects.equals(a.rawEntryScore(),b.rawEntryScore())
                &&a.parts().equals(b.parts())&&a.blockers().equals(b.blockers());
    }
    private ArrayList<String> notes(Request request){
        var notes=new ArrayList<>(NOTES);
        notes.add("횡보장 반등은 진입 신호의 중심선·무효화선을 고정해요. 마감 종가의 무효화선 이탈→중심선 회복→박스 조건 소멸→보유 10봉 순서로 종료를 결정하고 다음 봉 시가에 체결해요. 봉 중 해당 가격 체결을 가정하지 않아요.");
        notes.add("횡보장 반등 규칙의 단독 준비기간은 62봉이지만, 네 방식 비교는 추세 방향·매매 시점 규칙과 단순 보유의 실제 공통 평가 기간을 그대로 사용해요. 자료 보류 중에도 보유분의 고정 가격·시간 종료 조건은 유지하며 7일·30일 관측은 매매 시점 규칙 전용이에요.");
        if(request.isAlt()){
            notes.add("선택한 알트 자체의 과거 가격·거래량을 사용하며 매매 시점 규칙은 같은 종목의 상위 주기를 확인해요. BTC 자료·종합 Regime·Funding·온체인 값으로 대신하지 않아요.");
            notes.add("요청 구간의 각 마감 판단을 가격 단위 확대 참조 계산과 대조해요. 정밀도 때문에 판단이 하나라도 달라지면 확대 가격으로 대체하지 않고 과거 성과 전체를 보류해요.");
            notes.add("알트 종목별 미사용 기간 검증은 별도예요. 현재 상장된 관심종목을 선택한 회고 분석이며 상장폐지 종목 제외 편향·실제 유동성·호가·시장 충격은 반영하지 않아요.");
        }
        return notes;
    }
    static boolean valid(List<TimingEngine.Bar> bars,CandleTimeframe tf){
        for(int i=0;i<bars.size();i++){var b=bars.get(i);var p=b.prices();
            if(p==null||p.openTime()==null||p.open()==null||p.high()==null||p.low()==null||p.close()==null||p.volume()==null
                ||p.low().signum()<=0||p.volume().signum()<0||p.high().compareTo(p.low())<0||p.high().compareTo(p.open())<0
                ||p.high().compareTo(p.close())<0||p.low().compareTo(p.open())>0||p.low().compareTo(p.close())>0
                ||!tf.floorOpenTime(p.openTime()).equals(p.openTime())||!tf.nextOpenTime(p.openTime()).equals(b.closeTime())
                ||i>0&&!bars.get(i-1).closeTime().equals(p.openTime()))return false;
        }return true;
    }
    /** Entire simulation uses exact decimal arithmetic; presentation alone rounds to doubles. */
    static Strategy simulate(String id,String title,List<TimingEngine.Bar> bars,List<Signal> signals,int first,BigDecimal feePercent,BigDecimal slippagePercent){
        BigDecimal fee=feePercent.divide(HUNDRED,MC),slip=slippagePercent.divide(HUNDRED,MC),cash=ONE,units=BigDecimal.ZERO,basis=ONE,buyPrice=ONE;
        Instant entryAt=null,signalAt=null;
        BigDecimal rawEntry=ONE;
        BigDecimal rangeTarget=null,rangeStop=null;
        int entryIndex=-1;
        BacktestDiagnostics.Decision entryEvidence=null;
        var diagnostics=new BacktestDiagnostics.Tracker(bars.get(first+1).prices().openTime(),bars.get(first+1).prices().open());
        int entries=0,wins=0,losses=0,even=0,exposed=0;
        double peak=1,drawdown=0,openReturn=0;
        var trades=new ArrayList<Trade>();var curve=new ArrayList<Point>();
        curve.add(new Point(bars.get(first+1).prices().openTime(),1));
        for(int i=first+1;i<bars.size();i++){
            var b=bars.get(i);var signal=signals.get(i-1);
            var rangeEvidence=signal.rangeEvidence();
            boolean buy=id.equals("hold")?i==first+1:id.equals("trend")?signal.trendScore()!=null&&signal.trendScore()>=60:
                id.equals("range")?rangeEvidence!=null&&rangeEvidence.quality().equals("READY")&&rangeEvidence.state().equals("BUY_REVIEW")&&rangeEvidence.metrics()!=null:
                signal.state().equals("BUY_REVIEW");
            int holdingBars=entryIndex<0?0:i-entryIndex;
            String rangeExit=id.equals("range")&&units.signum()>0?rangeExitReason(signal,bars.get(i-1).prices().close(),rangeTarget,rangeStop,holdingBars):null;
            boolean sell=id.equals("range")?rangeExit!=null:id.equals("trend")?signal.trendScore()!=null&&signal.trendScore()<40:id.equals("timing")&&Set.of("REDUCE_REVIEW","PROFIT_REVIEW").contains(signal.state());
            BigDecimal sellPrice=b.prices().open().multiply(ONE.subtract(slip),MC);
            BigDecimal proceeds=units.multiply(sellPrice,MC).multiply(ONE.subtract(fee),MC);
            // The order decision must not peek at its future fill. A gap can turn intended profit into a loss.
            BigDecimal expectedProceeds=units.multiply(bars.get(i-1).prices().close(),MC).multiply(ONE.subtract(slip),MC).multiply(ONE.subtract(fee),MC);
            if(id.equals("timing")&&signal.state().equals("PROFIT_REVIEW")&&pct(expectedProceeds.divide(basis,MC).subtract(ONE))<=0)sell=false;
            if(units.signum()>0&&sell){
                double pnl=pct(proceeds.divide(basis,MC).subtract(ONE));
                if(pnl>0)wins++;else if(pnl<0)losses++;else even++;
                String exitReason=id.equals("range")?rangeExit:id.equals("trend")?"TREND_BELOW_40":signal.state();
                var exitEvidence=id.equals("range")?BacktestDiagnostics.rangeExit(signal,bars.get(i-1).closeTime(),exitReason,
                    bars.get(i-1).prices().close(),rangeTarget,rangeStop,holdingBars):BacktestDiagnostics.decision(id,signal,bars.get(i-1).closeTime());
                var detail=BacktestDiagnostics.trade(entryAt,b.prices().openTime(),rawEntry,b.prices().open(),slip,basis,proceeds,
                    entryEvidence,exitEvidence,id.equals("range")?BacktestDiagnostics.rangeTrade(rangeTarget,rangeStop,holdingBars):null);
                trades.add(new Trade(signalAt,entryAt,bars.get(i-1).closeTime(),b.prices().openTime(),buyPrice.doubleValue(),sellPrice.doubleValue(),pnl,exitReason,true,detail));
                diagnostics.trade(rawEntry,b.prices().open(),slip);
                diagnostics.exit(b.prices().openTime(),b.prices().open());
                cash=proceeds;units=BigDecimal.ZERO;
            }else if(units.signum()==0&&buy){
                basis=cash;buyPrice=b.prices().open().multiply(ONE.add(slip),MC);
                units=cash.divide(buyPrice.multiply(ONE.add(fee),MC),MC);cash=BigDecimal.ZERO;
                signalAt=bars.get(i-1).closeTime();entryAt=b.prices().openTime();entries++;
                rawEntry=b.prices().open();entryEvidence=BacktestDiagnostics.decision(id,signal,signalAt);
                if(id.equals("range")){
                    rangeTarget=rangeEvidence.metrics().center();rangeStop=rangeEvidence.metrics().invalidation();entryIndex=i;
                }
                diagnostics.enter(entryAt,rawEntry);
            }
            if(units.signum()>0)exposed++;
            BigDecimal value=cash.add(units.multiply(b.prices().close(),MC).multiply(ONE.subtract(slip),MC).multiply(ONE.subtract(fee),MC));
            double equity=value.doubleValue();peak=Math.max(peak,equity);drawdown=Math.max(drawdown,(peak-equity)/peak*100);
            curve.add(new Point(b.closeTime(),equity));
        }
        if(units.signum()>0){
            BigDecimal value=units.multiply(bars.getLast().prices().close(),MC).multiply(ONE.subtract(slip),MC).multiply(ONE.subtract(fee),MC);
            openReturn=pct(value.divide(basis,MC).subtract(ONE));
            var last=bars.getLast();
            var detail=BacktestDiagnostics.trade(entryAt,last.closeTime(),rawEntry,last.prices().close(),slip,basis,value,entryEvidence,null,
                id.equals("range")?BacktestDiagnostics.rangeTrade(rangeTarget,rangeStop,bars.size()-entryIndex):null);
            trades.add(new Trade(signalAt,entryAt,null,null,buyPrice.doubleValue(),null,openReturn,"OPEN",false,detail));
            diagnostics.trade(rawEntry,last.prices().close(),slip);
        }
        int completed=wins+losses+even;
        return new Strategy(id,title,(curve.getLast().value()-1)*100,drawdown,entries,completed,wins,losses,even,
            completed==0?null:100.0*wins/completed,100.0*exposed/(bars.size()-first-1),units.signum()>0,openReturn,List.copyOf(trades),List.copyOf(curve),
            diagnostics.finish(bars.getLast().closeTime(),bars.getLast().prices().close(),(curve.getLast().value()-1)*100));
    }
    /** Decisions see only the completed signal bar; stop/target are immutable entry references, not fill prices. */
    static String rangeExitReason(Signal signal,BigDecimal close,BigDecimal target,BigDecimal stop,int holdingBars){
        if(close.compareTo(stop)<=0)return "RANGE_STOP";
        if(close.compareTo(target)>=0)return "RANGE_TARGET";
        var observed=signal.rangeEvidence();
        if(observed!=null&&observed.quality().equals("READY")&&Set.of("NOT_APPLICABLE","RANGE_BREAK").contains(observed.state()))return "RANGE_INVALIDATED";
        return holdingBars>=10?"RANGE_TIMEOUT":null;
    }
    static Outcome outcome(int days,List<TimingEngine.Bar> bars,List<Signal> signals,int first,Request request){
        int eligible=0,completed=0,positive=0,overlap=0,unfinished=0;
        Instant occupiedUntil=Instant.MIN;
        BigDecimal fee=request.feePercent().divide(HUNDRED,MC),slip=request.slippagePercent().divide(HUNDRED,MC);
        for(int i=first+1;i<bars.size();i++){
            if(!signals.get(i-1).state().equals("BUY_REVIEW"))continue;
            eligible++;Instant entry=bars.get(i).prices().openTime(),target=entry.plus(Duration.ofDays(days));
            if(entry.isBefore(occupiedUntil)){overlap++;continue;}
            int j=i;while(j<bars.size()&&bars.get(j).closeTime().isBefore(target))j++;
            if(j==bars.size()){unfinished++;continue;}
            occupiedUntil=bars.get(j).closeTime();completed++;
            BigDecimal cost=bars.get(i).prices().open().multiply(ONE.add(slip),MC).multiply(ONE.add(fee),MC);
            BigDecimal proceeds=bars.get(j).prices().close().multiply(ONE.subtract(slip),MC).multiply(ONE.subtract(fee),MC);
            if(proceeds.compareTo(cost)>0)positive++;
        }
        return new Outcome(days,eligible,completed,positive,overlap,unfinished,completed==0?null:100.0*positive/completed,
            completed<30?"SMALL_SAMPLE":"HISTORICAL_ONLY");
    }
    private Report empty(Request r,Instant at,String hash,String status,List<Coverage> coverage,String reason){
        var notes=notes(r);notes.addFirst(reason);
        return new Report(VERSION,TimingEngine.VERSION,TrendStateEngine.RULE_VERSION,hash,at,r,status,null,null,0,0,List.copyOf(coverage),List.of(),List.of(),List.copyOf(notes),null,RangeReboundEngine.VERSION);
    }
    private static double pct(BigDecimal value){return value.multiply(HUNDRED,MC).setScale(12,RoundingMode.HALF_EVEN).doubleValue();}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
