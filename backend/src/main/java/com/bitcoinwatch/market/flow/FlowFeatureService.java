package com.bitcoinwatch.market.flow;

import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.*;
import com.bitcoinwatch.market.history.MarketHistoryStore;
import java.math.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class FlowFeatureService {
    private final FlowTapeStore tape;private final MarketHistoryStore history;private final CandleQueryService candles;private final JdbcTemplate jdbc;private final FlowExternalStore external;
    public FlowFeatureService(FlowTapeStore tape,MarketHistoryStore history,CandleQueryService candles,JdbcTemplate jdbc,FlowExternalStore external){this.tape=tape;this.history=history;this.candles=candles;this.jdbc=jdbc;this.external=external;}
    public FlowFeatures capture(MarketFlowEngine.Inputs input){
        Instant at=input.asOf(),end=at.minusSeconds(20).truncatedTo(ChronoUnit.HOURS);
        var fs=new ArrayList<FlowFeatures.Feature>();
        var bars=candles.latest(MarketDataProviderId.BINANCE_SPOT,"BTCUSDT",CandleTimeframe.HOUR_1,220).stream()
                .filter(c->c.isClosed()&&!c.getReceivedAt().isAfter(at)&&c.getCloseTime().isBefore(end)).toList();
        var close=new TreeMap<Instant,MarketCandle>();bars.forEach(c->close.put(c.getOpenTime().plusSeconds(3600),c));
        var last=close.get(end);var prior=close.get(end.minusSeconds(14400));
        boolean price=last!=null&&prior!=null;
        for(int i=0;i<=4;i++)if(!close.containsKey(end.minusSeconds(i*3600L)))price=false;
        fs.add(feature("PRICE_CHANGE_4H",price?FlowFeatures.change(prior.getClosePrice(),last.getClosePrice()):null,"%",end.minusSeconds(14400),end,"Binance 현물 동일 4시간 창·1시간 마감봉 종가",price?List.of(prior.getId().toString(),last.getId().toString()):List.of()));
        fs.add(feature("REFERENCE_PRICE",price?last.getClosePrice():null,"USDT",end,end,"성과 평가 기준: 당시 최신 1시간 마감 종가",price?List.of(last.getId().toString()):List.of()));
        // Fixed trailing range, excluding both tested candles; no future-confirmed pivots.
        var four=candles.latest(MarketDataProviderId.BINANCE_SPOT,"BTCUSDT",CandleTimeframe.HOUR_4,24).stream().filter(c->c.isClosed()&&!c.getReceivedAt().isAfter(at)&&c.getCloseTime().isBefore(end)).toList();
        boolean structure=four.size()>=22;var tail=structure?four.subList(four.size()-22,four.size()):List.<MarketCandle>of();
        for(int i=1;i<tail.size();i++)if(!tail.get(i).getOpenTime().equals(tail.get(i-1).getOpenTime().plusSeconds(14400)))structure=false;
        if(structure&&tail.getLast().getCloseTime().isBefore(end.minusSeconds(14401)))structure=false;
        BigDecimal support=null,breakout=null,broken=null;
        if(structure){
            BigDecimal low=tail.subList(0,20).stream().map(MarketCandle::getLowPrice).min(Comparator.naturalOrder()).orElseThrow();
            BigDecimal high=tail.subList(0,20).stream().map(MarketCandle::getHighPrice).max(Comparator.naturalOrder()).orElseThrow();
            var prev=tail.get(20);var current=tail.get(21);support=current.getClosePrice().compareTo(low)>=0?BigDecimal.ONE:BigDecimal.ZERO;
            breakout=prev.getClosePrice().compareTo(high)>0&&current.getClosePrice().compareTo(high)>=0?BigDecimal.ONE:BigDecimal.ZERO;
            broken=current.getClosePrice().compareTo(low)<0||prev.getClosePrice().compareTo(high)>0&&current.getClosePrice().compareTo(high)<0?BigDecimal.ONE:BigDecimal.ZERO;
        }
        for(var e:List.of("SUPPORT_HELD","BREAKOUT_HELD","STRUCTURE_BROKEN"))fs.add(feature(e,e.equals("SUPPORT_HELD")?support:e.equals("BREAKOUT_HELD")?breakout:broken,"boolean",structure?tail.getFirst().getOpenTime():null,structure?tail.getLast().getCloseTime():null,"직전 20개 4시간 고저 범위·마감 2개 확인; 명시적 가격 조건이며 미래 피벗 없음",structure?tail.stream().map(c->c.getId().toString()).toList():List.of()));
        var base=new MarketFlowEngine().evaluate(input);
        for(String provider:List.of("BINANCE_FUTURES","BYBIT")){
            var points=history.observations("OPEN_INTEREST_BTC",provider,"BTCUSDT",end.minusSeconds(14400),end,at,500);
            var first=points.stream().filter(p->p.end().equals(end.minusSeconds(14400))).toList();var lastOi=points.stream().filter(p->p.end().equals(end)).toList();
            boolean compatible=first.size()==1&&lastOi.size()==1&&first.getFirst().basis().equals(lastOi.getFirst().basis())&&"BTC".equals(lastOi.getFirst().unit())
                    &&(provider.equals("BINANCE_FUTURES")?"BINANCE_REPORTED_BTC".equals(lastOi.getFirst().basis()):Set.of("BYBIT_SINGLE_SIDE","BYBIT_BOTH_SIDES_DIVIDED_BY_TWO").contains(lastOi.getFirst().basis()));
            var oi=feature(provider+"_OI_4H",compatible?FlowFeatures.change(first.getFirst().value(),lastOi.getFirst().value()):null,"%",end.minusSeconds(14400),end,"거래소별 단측 BTC 수량; 동일 basis·정확한 양 끝 시각만 비교",compatible?List.of(first.getFirst().id(),lastOi.getFirst().id()):List.of());fs.add(oi);
            fs.add(FlowFeatures.distribution(provider+"_OI_PERCENTILE",oi.value(),samples(provider,"OI_4H",at).stream().filter(s->s.at().isBefore(end)).toList(),at,1728));
            var funding=base.evidence().stream().filter(e->e.id().equals(provider+"_SETTLED")&&e.usable()).findFirst();
            var p=input.derivatives()==null?null:input.derivatives().providers().stream().filter(v->v.provider().equals(provider)).findFirst().orElse(null);
            BigDecimal normalized=funding.isPresent()&&p!=null?p.metrics().fundingRate8hPercent():null;
            fs.add(feature(provider+"_FUNDING_8H",normalized,"%",null,funding.isPresent()?funding.get().windowEnd():null,"정산 주기 인증을 통과한 확정 Funding만 8시간 비례 환산",List.of()));
            var samples=samples(provider,"FUNDING_8H",at);fs.add(FlowFeatures.distribution(provider+"_FUNDING_PERCENTILE",normalized,samples.stream().filter(s->funding.isPresent()&&s.at().isBefore(funding.get().windowEnd())).toList(),at,90));
            var latest=samples.stream().filter(s->s.at().isBefore(at)&&!s.availableAt().isAfter(at)).sorted(Comparator.comparing(FlowFeatures.Sample::at)).toList();
            boolean consecutive=latest.size()>=2&&normalized!=null&&funding.isPresent();
            if(consecutive){var a=latest.get(latest.size()-2);var b=latest.getLast();consecutive=b.at().equals(funding.get().windowEnd())&&p!=null&&com.bitcoinwatch.market.derivatives.FundingIntervalPolicy.matchesInterval(a.at(),b.at(),p.metrics().fundingIntervalHours());}
            fs.add(feature(provider+"_FUNDING_POSITIVE_PERSISTENCE",consecutive?(latest.get(latest.size()-2).value().signum()>0&&normalized.signum()>0?BigDecimal.ONE:BigDecimal.ZERO):null,"boolean",null,funding.isPresent()?funding.get().windowEnd():null,"최근 두 검증 정산의 양수 지속 여부; 24시간보다 긴 공백은 보류",List.of()));
        }
        fs.addAll(external.features(at));
        return new FlowFeatures(end,tape.windows(end,at),fs);
    }
    private List<FlowFeatures.Sample> samples(String provider,String metric,Instant at){return jdbc.query("SELECT observed_at,available_at,value_text FROM market_flow_sample WHERE provider=? AND metric=? AND observed_at>=? AND available_at<=? ORDER BY observed_at",
            (r,n)->new FlowFeatures.Sample(r.getTimestamp(1).toInstant(),r.getTimestamp(2).toInstant(),new BigDecimal(r.getString(3))),provider,metric,Timestamp.from(at.minusSeconds(90L*86400)),Timestamp.from(at));}
    public void recordSamples(FlowFeatures features,Instant at){
        for(String provider:List.of("BINANCE_FUTURES","BYBIT"))for(String metric:List.of("OI_4H","FUNDING_8H")){
            var f=features.get(provider+"_"+metric);if(!f.ready()||f.through()==null)continue;
            if(jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_sample WHERE metric=? AND provider=? AND observed_at=?",Integer.class,metric,provider,Timestamp.from(f.through()))==0)
                jdbc.update("INSERT INTO market_flow_sample VALUES (?,?,?,?,?)",metric,provider,Timestamp.from(f.through()),Timestamp.from(at),f.value().toPlainString());
        }
    }
    private static FlowFeatures.Feature feature(String id,BigDecimal value,String unit,Instant from,Instant end,String basis,List<String> ids){return new FlowFeatures.Feature(id,value==null?"MISSING":"READY",value,unit,from,end,basis,ids);}
}
