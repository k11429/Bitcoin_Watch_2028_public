package com.bitcoinwatch.market.flow;

import java.math.*;
import java.net.URI;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.ObjectMapper;

/** Licensed/manual evidence boundary. Server never fetches user-supplied URLs. */
@Service
public class FlowExternalStore {
    public static final Map<String,String> UNITS=Map.of("WHALE_BALANCE","BTC","EXCHANGE_NETFLOW","BTC/day","LTH_REALIZED_PROFIT","USD/day",
            "STH_SOPR","ratio","STH_REALIZED_PRICE","USD","INSTITUTION_HOLDINGS","BTC","BTC_KRW","KRW","BTC_USDT","USDT","USD_KRW","KRW/USD","USDT_USD","USD/USDT");
    public record Input(String metric,BigDecimal value,Instant observationAt,Instant publishedAt,String provider,String sourceUrl,
            String definitionVersion,String labelVersion,boolean entityAdjusted,boolean authorizedUse,String note,int expectedRevision) { }
    public record Entry(String id,int revision,Instant availableAt,String payloadHash,Input input) { }
    private final JdbcTemplate jdbc;private final ObjectMapper json;private final Clock clock;
    public FlowExternalStore(JdbcTemplate jdbc,ObjectMapper json,Clock marketDataClock){this.jdbc=jdbc;this.json=json;this.clock=marketDataClock;}
    @Transactional public Entry add(Input i){
        validate(i,clock.instant());jdbc.queryForObject("SELECT id FROM market_flow_lock WHERE id=1 FOR UPDATE",Integer.class);
        int old=jdbc.queryForObject("SELECT COALESCE(MAX(revision),0) FROM market_flow_external_revision WHERE metric=? AND observation_at=?",Integer.class,i.metric(),Timestamp.from(i.observationAt()));
        if(old!=i.expectedRevision())throw new ResponseStatusException(HttpStatus.CONFLICT,"자료 버전이 달라요. 최신 기록을 확인해 주세요.");
        var e=new Entry(UUID.randomUUID().toString(),old+1,clock.instant(),MarketFlowStore.hash(json.writeValueAsString(i)),i);
        jdbc.update("INSERT INTO market_flow_external_revision VALUES (?,?,?,?,?,?,?)",e.id(),i.metric(),Timestamp.from(i.observationAt()),e.revision(),Timestamp.from(e.availableAt()),e.payloadHash(),json.writeValueAsString(e));return e;
    }
    static void validate(Input i,Instant at){
        if(i==null||!UNITS.containsKey(Objects.toString(i.metric(),""))||i.value()==null||i.value().abs().compareTo(new BigDecimal("1000000000000000"))>0||i.value().scale()>8
                ||i.observationAt()==null||i.observationAt().isAfter(at)||i.observationAt().isBefore(at.minusSeconds(366L*86400))||i.publishedAt()==null||i.publishedAt().isBefore(i.observationAt())||i.publishedAt().isAfter(at)
                ||!text(i.provider(),2,80)||!text(i.definitionVersion(),2,120)||!text(i.labelVersion(),1,120)||!text(i.note(),2,500)||i.expectedRevision()<0||!i.authorizedUse())throw new IllegalArgumentException("지표·시각·정의·출처 이용 권한·변경 사유를 확인해 주세요.");
        if(!i.metric().equals("EXCHANGE_NETFLOW")&&(i.value().signum()<0||Set.of("STH_SOPR","STH_REALIZED_PRICE","BTC_KRW","BTC_USDT","USD_KRW","USDT_USD").contains(i.metric())&&i.value().signum()==0))throw new IllegalArgumentException("이 지표의 관측값 범위를 확인해 주세요.");
        if(i.sourceUrl()==null||i.sourceUrl().length()>500)throw new IllegalArgumentException("원문 HTTPS 주소가 필요해요.");
        var uri=URI.create(i.sourceUrl());if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null||uri.getPort()!=-1||!uri.getHost().contains(".")||uri.getHost().matches("[0-9.]+")||uri.getHost().endsWith(".local"))throw new IllegalArgumentException("공개 원문 HTTPS 주소만 사용할 수 있어요.");
    }
    private static boolean text(String s,int min,int max){return s!=null&&s.trim().length()>=min&&s.length()<=max&&!s.contains("\u0000");}
    public List<Entry> entries(Instant at){return jdbc.query("SELECT payload_json FROM market_flow_external_revision WHERE available_at<=? ORDER BY available_at DESC LIMIT 500",(r,n)->json.readValue(r.getString(1),Entry.class),Timestamp.from(at));}
    public List<FlowFeatures.Feature> features(Instant at){return features(entries(at),at);}
    static List<FlowFeatures.Feature> features(List<Entry> all,Instant at){
        var fs=new ArrayList<FlowFeatures.Feature>();var latest=new HashMap<String,List<Entry>>();
        for(String metric:UNITS.keySet()){
            var versions=new TreeMap<Instant,Entry>();
            all.stream().filter(e->e.input().metric().equals(metric)&&!e.availableAt().isAfter(at)&&!e.input().publishedAt().isAfter(at)&&!e.input().observationAt().isAfter(at)).forEach(e->versions.merge(e.input().observationAt(),e,(a,b)->a.revision()>b.revision()?a:b));
            var series=new ArrayList<>(versions.values());latest.put(metric,series);var e=series.isEmpty()?null:series.getLast();
            boolean fresh=e!=null&&!e.input().observationAt().isBefore(at.minusSeconds(metric.equals("INSTITUTION_HOLDINGS")?100L*86400:3L*86400));
            fs.add(new FlowFeatures.Feature("EXTERNAL_"+metric,fresh?"READY":"MISSING",fresh?e.input().value():null,UNITS.get(metric),null,e==null?null:e.input().observationAt(),
                    "관리자 확인 입력 · "+(e==null?"미연결":e.input().provider()+" · "+e.input().sourceUrl()+" · 정의 "+e.input().definitionVersion()+" / 라벨 "+e.input().labelVersion())+". 앱의 독립 검증이나 기관 매매 시점 확인이 아니에요.",e==null?List.of():List.of(e.id())));
        }
        var exchange=change(latest.get("EXCHANGE_NETFLOW"),at);var profit=change(latest.get("LTH_REALIZED_PROFIT"),at);var whale=change(latest.get("WHALE_BALANCE"),at);
        boolean known=exchange!=null&&(profit!=null||whale!=null);boolean pressure=known&&exchange.signum()>0&&(profit!=null&&profit.signum()>0||whale!=null&&whale.signum()<0);
        var exchangeSeries=latest.get("EXCHANGE_NETFLOW");if(known&&exchangeSeries.getLast().input().value().signum()<=0)pressure=false;
        fs.add(new FlowFeatures.Feature("EXTERNAL_SUPPLY_PRESSURE",known?"READY":"MISSING",known?(pressure?BigDecimal.ONE:BigDecimal.ZERO):null,"boolean",null,known?exchangeSeries.getLast().input().observationAt():null,
                "엔티티 보정·동일 공급자/정의/라벨의 1~3일 간격 비교. 양수 거래소 순유입 증가 + 장기보유자 실현이익 증가 또는 고래 잔고 감소. 잠재 압력이지 실제 매도 증명이 아니에요.",all.stream().limit(12).map(Entry::id).toList()));
        var quotes=List.of("BTC_KRW","BTC_USDT","USD_KRW","USDT_USD").stream().map(k->latest.get(k).isEmpty()?null:latest.get(k).getLast()).toList();
        boolean synchronizedQuotes=quotes.stream().allMatch(q->q!=null&&!q.input().observationAt().isBefore(at.minusSeconds(180)));
        if(synchronizedQuotes){var min=quotes.stream().map(q->q.input().observationAt()).min(Comparator.naturalOrder()).orElseThrow();var max=quotes.stream().map(q->q.input().observationAt()).max(Comparator.naturalOrder()).orElseThrow();synchronizedQuotes=Duration.between(min,max).toSeconds()<=60;}
        BigDecimal premium=null;if(synchronizedQuotes){var foreign=quotes.get(1).input().value().multiply(quotes.get(2).input().value()).multiply(quotes.get(3).input().value());premium=FlowFeatures.change(foreign,quotes.getFirst().input().value());}
        fs.add(new FlowFeatures.Feature("KIMCHI_PREMIUM",premium==null?"MISSING":"READY",premium,"%",null,premium==null?null:quotes.getFirst().input().observationAt(),"확인 입력 BTC_KRW / (BTC_USDT × USDT_USD × USD_KRW) − 1, ×100. 원천 시각 차이 60초 이내·각 3분 이내. 1 USDT=1 USD를 가정하지 않아요.",premium==null?List.of():quotes.stream().map(Entry::id).toList()));
        return fs;
    }
    private static BigDecimal change(List<Entry> series,Instant at){
        if(series.size()<2)return null;var a=series.get(series.size()-2);var b=series.getLast();var x=a.input();var y=b.input();long distance=Duration.between(x.observationAt(),y.observationAt()).toSeconds();
        if(!x.entityAdjusted()||!y.entityAdjusted()||!x.provider().equals(y.provider())||!x.definitionVersion().equals(y.definitionVersion())||!x.labelVersion().equals(y.labelVersion())||distance<86400||distance>3*86400||y.observationAt().isBefore(at.minusSeconds(3*86400)))return null;
        return y.value().subtract(x.value());
    }
}
