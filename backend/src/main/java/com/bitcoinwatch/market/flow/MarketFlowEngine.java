package com.bitcoinwatch.market.flow;

import com.bitcoinwatch.analysis.structure.TrendStateResult;
import com.bitcoinwatch.market.derivatives.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** P0-A evidence assessment. Missing CVD/liquidations cannot be substituted by price or ETF. */
@Component
public class MarketFlowEngine {
    public static final String VERSION = "market-flow-p0a-v1";
    public record Inputs(Instant asOf, String compositeSnapshotId, TrendStateResult trend,
            DerivativesContext derivatives, Map<String,FundingQuoteStore.State> quotes, List<EtfFlows.Entry> etf,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) FlowFeatures flow) {
        public Inputs { quotes=Map.copyOf(quotes);etf=List.copyOf(etf); }
        public Inputs(Instant asOf,String snapshot,TrendStateResult trend,DerivativesContext derivatives,Map<String,FundingQuoteStore.State> quotes,List<EtfFlows.Entry> etf){this(asOf,snapshot,trend,derivatives,quotes,etf,null);}
    }
    public record Evidence(String id, String label, String status, boolean usable, BigDecimal value, String unit,
            BigDecimal changePercent, Instant windowStart, Instant windowEnd, Instant availableAt,
            String source, String basis, String detail) { }
    public record Condition(String label, String status, String detail) { }
    public record Candidate(String code, String label, String status, List<Condition> conditions, String counterEvidence) { }
    public record Assessment(String version, Instant asOf, String market, String state, String priceStructure,
            String flowDriver, String supplyPressure, String quality, int usableEvidence, int totalEvidence,
            Instant candleThrough, List<Evidence> evidence, List<Candidate> candidates, EtfFlows.View etf,
            List<String> limitations, boolean includedInScores, boolean historicalReplayEligible) { }

    public Assessment evaluate(Inputs input) {
        Instant at=Objects.requireNonNull(input.asOf());
        var evidence=new ArrayList<Evidence>();
        var frames=new HashMap<String,TrendStateResult.TimeframeEvidence>();
        for (String period:List.of("4h","1d")) {
            var found=input.trend()==null || !at.equals(input.trend().asOf()) ? List.<TrendStateResult.TimeframeEvidence>of()
                    : input.trend().timeframes().stream().filter(f->period.equals(f.timeframe())).toList();
            var f=found.size()==1 ? found.getFirst():null;
            boolean ready=f!=null && Set.of("READY","PARTIAL").contains(f.status()) && f.score()!=null
                    && f.score()>=0 && f.score()<=100 && f.candleCount()>=200 && positive(f.close())
                    && fresh(f.asOf(),at,period.equals("4h")?16200:88200) && available(f.receivedAt(),at)
                    && Set.of("STRONG_UPTREND","UPTREND","SIDEWAYS","DOWNTREND","STRONG_DOWNTREND").contains(f.state());
            if(ready) frames.put(period,f);
            evidence.add(new Evidence("PRICE_"+period,period.equals("4h")?"4시간 가격 구조":"일간 가격 구조",
                    ready?"READY":f==null?"MISSING":"HELD",ready,f==null?null:f.close(),"USDT",null,null,
                    f==null?null:f.asOf(),f==null?null:f.receivedAt(),"https://data-api.binance.vision","BINANCE_SPOT:BTCUSDT:CLOSED:"+period,
                    ready?"기존 마감봉 추세 규칙: "+direction(f.state())+". 가격 구조만으로 현물 매수·고래 축적을 확인하지 않아요."
                            :"마감봉·시각·연속성·최소 이력이 확인되지 않아 가격 구조를 보류해요."));
        }
        var providers=input.derivatives()==null || !at.equals(input.derivatives().asOf()) ? List.<DerivativesContext.ProviderContext>of():input.derivatives().providers();
        for(String provider:List.of("BINANCE_FUTURES","BYBIT")) {
            var matches=providers.stream().filter(p->provider.equals(p.provider())).toList();
            var p=matches.size()==1?matches.getFirst():null;
            var m=p==null?null:p.metrics();
            boolean scope=p!=null && "BTCUSDT".equals(p.symbol()) && fresh(p.receivedAt(),at,180)
                    && Set.of("READY","PARTIAL").contains(p.status());
            boolean oiBasis=p!=null && (provider.equals("BYBIT") ? Set.of("BYBIT_SINGLE_SIDE","BYBIT_BOTH_SIDES_DIVIDED_BY_TWO").contains(Objects.toString(p.openInterestBasis(),""))
                    : "BINANCE_REPORTED_BTC".equals(p.openInterestBasis()));
            boolean oi=scope && oiBasis && m!=null && "READY".equals(p.priceOiQuality()) && positive(m.openInterestBtc())
                    && positive(m.priceUsdt()) && m.openInterestChangePercent()!=null && m.openInterestChangePercent().compareTo(BigDecimal.valueOf(-100))>0
                    && m.priceChangePercent()!=null && fresh(m.windowEnd(),at,900) && m.windowStart()!=null
                    && Duration.between(m.windowStart(),m.windowEnd()).equals(Duration.ofHours(1));
            evidence.add(new Evidence(provider+"_OI",name(provider)+" OI 수량",oi?"READY":p==null?"MISSING":"HELD",oi,
                    m==null?null:m.openInterestBtc(),"BTC",m==null?null:m.openInterestChangePercent(),
                    m==null?null:m.windowStart(),m==null?null:m.windowEnd(),p==null?null:p.receivedAt(),source(provider),
                    p==null?"UNKNOWN":Objects.toString(p.openInterestBasis(),"UNKNOWN"),
                    "단측 BTC 수량의 1시간 증감이에요. 명목액 상승과 신규 계약 증가를 구분하며 거래소끼리 합산하지 않아요. 가격 동반 변화: "
                            +(m==null||m.priceChangePercent()==null?"미확인":m.priceChangePercent().toPlainString()+"%")
                            +". OI 감소만으로 청산·숏커버링을 확정하지 않아요."));
            boolean settled=scope && m!=null && "READY".equals(p.fundingQuality()) && m.fundingRate8hPercent()!=null && m.fundingRatePercent()!=null
                    && m.fundingIntervalHours()!=null && m.fundingIntervalHours().compareTo(BigDecimal.ONE)>=0
                    && m.fundingIntervalHours().compareTo(BigDecimal.valueOf(24))<=0
                    && fresh(m.fundingAt(),at,m.fundingIntervalHours().multiply(BigDecimal.valueOf(3600)).longValue()+1800);
            evidence.add(new Evidence(provider+"_SETTLED",name(provider)+" 확정 Funding",settled?"READY":p==null?"MISSING":"HELD",settled,
                    m==null?null:m.fundingRatePercent(),"%",null,null,m==null?null:m.fundingAt(),p==null?null:p.receivedAt(),source(provider),
                    "SETTLED_RAW_PERCENT", "실제 정산 요율. 원천 주기: "+(m==null||m.fundingIntervalHours()==null?"검증 대기":m.fundingIntervalHours()+"시간")
                    +" / 8시간 환산: "+(settled?m.fundingRate8hPercent()+"%":"보류")+". 90일 백분위·지속성은 아직 판정하지 않아요."
                    +(p==null?"":" 원천 품질: "+p.fundingQuality())));
            var state=input.quotes().get(provider);var q=state==null?null:state.quote();
            boolean quote=state!=null && "SUCCESS".equals(state.status()) && q!=null && provider.equals(q.provider())
                    && fresh(q.receivedAt(),at,180) && fresh(q.observedAt(),at,180) && q.nextFundingAt().isAfter(at);
            evidence.add(new Evidence(provider+"_QUOTE",name(provider)+" 예상 Funding",quote?"READY":state==null?"MISSING":"HELD",quote,
                    q==null?null:q.rate().multiply(BigDecimal.valueOf(100)),"%",null,null,q==null?null:q.observedAt(),q==null?null:q.receivedAt(),source(provider),
                    "LIVE_QUOTE_PERCENT","정산 전 변할 수 있는 요율. 다음 정산: "+(q==null?"미확인":q.nextFundingAt())
                    +" / 주기: "+(q==null||q.intervalMinutes()==null?"미확인":q.intervalMinutes()+"분")+". 확정 요율과 합산하지 않아요."));
        }
        var etf=EtfFlows.evaluate(input.etf(),at);
        var etf5=etf.windows().stream().filter(w->w.tradingDays()==5).findFirst().orElseThrow();
        evidence.add(new Evidence("ETF_5D","ETF 5거래일 순유입",etf5.status(),etf5.status().equals("READY"),etf5.netUsd(),"USD",null,
                etf5.from()==null?null:EtfCalendar.close(etf5.from()),etf5.through()==null?null:EtfCalendar.close(etf5.through()),
                etf.entries().stream().filter(e->etf5.entryIds().contains(e.id())).map(EtfFlows.Entry::availableAt).max(Comparator.naturalOrder()).orElse(null),
                "https://farside.co.uk/btc/",EtfFlows.COVERAGE,"관리자가 출처를 확인한 미국 거래일 전체 집계. 게시·수정 시각과 입력 가능 시각을 보존해요. ETF 유입 하나로 다른 위험을 무효화하지 않아요."));
        for(var missing:List.of(new String[]{"SPOT_CVD","복수 현물시장 CVD"},new String[]{"FUTURES_CVD","선물 CVD"},
                new String[]{"LIQUIDATIONS","롱·숏 실제 청산"},new String[]{"WHALE","엔티티 보정 고래·공급 자료"}))
            evidence.add(new Evidence(missing[0],missing[1],"NOT_INTEGRATED",false,null,"",null,null,null,null,"","NOT_INTEGRATED",
                    "다음 수집 단계예요. 값이 없다는 것은 0·중립·안전이 아니며 가격·OI로 대체하지 않아요."));
        String price=frames.size()!=2?"UNKNOWN":direction(frames.get("4h").state()).equals(direction(frames.get("1d").state()))
                ?direction(frames.get("4h").state()):"MIXED";
        var up=condition("4시간·일간 가격 구조 상승",price.equals("UNKNOWN")?"UNKNOWN":price.equals("UP")?"MET":"NOT_MET",
                "기존 두 주기의 마감봉 추세 상태를 각각 확인해요. 혼재는 상승 확인이 아니에요.");
        var demand=condition("5거래일 ETF 순유입 양수",!etf5.status().equals("READY")?"UNKNOWN":etf5.netUsd().signum()>0?"MET":"NOT_MET",
                "초기 참고 조건이며 이전 기간 대비 수요 개선·현물 매수의 증명은 아니에요.");
        var candidates=List.of(
                candidate("SPOT_SUPPORTED_RALLY","현물 동반 상승",List.of(up,unknown("복수 현물시장 CVD 양호"),demand,unknown("수요의 기간 간 개선")),"가격 상승에도 현물 방향이 악화되는지 확인해야 해요."),
                candidate("POST_BREAKOUT_CONSOLIDATION","돌파 후 가격 소화",List.of(unknown("확인된 돌파 구간 유지"),unknown("동일 창의 현물·파생 흐름 확인")),"지지 이탈과 현물 매도 확대는 가격 소화 해석의 반증이에요."),
                candidate("HEALTHY_PULLBACK_CANDIDATE","건강한 조정 후보",List.of(unknown("조정 중 4시간 지지 유지"),unknown("수량 OI 정체·감소와 Funding 정상화"),unknown("현물 매도 완화"),demand),"지지 이탈·ETF 지속 유출·현물 매도 확산을 함께 확인해야 해요."),
                candidate("LEVERAGE_BUILDUP_RISK","레버리지 확대 위험",List.of(unknown("OI·Funding의 과거 90일 분포 상단"),unknown("같은 창의 현물 수요 부진")),"현물 수요 동반·과열 해소를 확인해야 해요. 예상 Funding 하나로 판정하지 않아요."),
                candidate("SHORT_COVERING_CANDIDATE","숏커버링 후보",List.of(up,unknown("숏 청산 비정상 급증"),unknown("같은 창의 OI·Funding 비교")),"청산 감소 뒤 현물 매수·상승이 지속되면 다른 동력도 함께 설명해야 해요."),
                candidate("LEVERAGE_FLUSH","레버리지 청산",List.of(unknown("가격 하락·수량 OI 급감"),unknown("롱 청산 급증")),"현물 매도도 지속되는지 확인하기 전에는 건강한 청산으로 부르지 않아요."),
                candidate("DISTRIBUTION_RISK","분배 위험",List.of(unknown("돌파 실패·가격 구조 훼손"),unknown("복수 현물시장의 지속 매도"),unknown("ETF 유출 또는 검증된 공급 압력 증가")),"현물 수요 회복·지지 재탈환을 확인해야 해요. Funding 과열은 필수 조건이 아니에요."));
        int used=(int)evidence.stream().filter(Evidence::usable).count();
        var baseline = new Assessment(VERSION,at,"BTC", "INSUFFICIENT_DATA",price,"UNKNOWN","UNKNOWN",used==0?"INSUFFICIENT":"LIMITED",used,evidence.size(),
                frames.containsKey("4h")?frames.get("4h").asOf():null,List.copyOf(evidence),candidates,etf,
                List.of("P0-A 관측 기반: CVD·청산·공급 자료와 국면별 동일 창 특징이 연결되기 전에는 수급 국면을 확정하지 않아요.",
                        "가격은 4시간·일간, OI는 1시간, Funding은 정산 회차, ETF는 미국 거래일 기준이에요. 서로 다른 창을 단일 인과관계로 합치지 않아요.",
                        "자료 확보 개수는 정확도·상승 확률이 아니에요. 기존 Regime·Signal·세 규칙 점수에 반영하지 않아요.",
                        "신규 규칙은 검증 전 연구용이에요. 자동 주문·푸시 알림은 하지 않으며 누락을 위험 해소로 해석하지 않아요."),false,false);
        return input.flow()==null?baseline:FlowRules.evaluate(baseline,input.flow());
    }
    private static Candidate candidate(String code,String label,List<Condition> conditions,String counter) {
        String status=conditions.stream().anyMatch(c->c.status().equals("UNKNOWN"))?"UNKNOWN":conditions.stream().allMatch(c->c.status().equals("MET"))?"MET":"NOT_MET";
        return new Candidate(code,label,status,conditions,counter);
    }
    private static Condition condition(String label,String state,String text){return new Condition(label,state,text);}
    private static Condition unknown(String label){return condition(label,"UNKNOWN","미연결 자료 또는 아직 고정·검증하지 않은 조건이에요.");}
    private static String name(String p){return p.equals("BYBIT")?"Bybit":"Binance Futures";}
    private static String source(String p){return p.equals("BYBIT")?"https://api.bybit.com":"https://fapi.binance.com";}
    private static boolean positive(BigDecimal n){return n!=null&&n.signum()>0;}
    private static boolean available(Instant t,Instant at){return t!=null&&!t.isAfter(at);}
    private static boolean fresh(Instant t,Instant at,long seconds){return available(t,at)&&!t.isBefore(at.minusSeconds(seconds));}
    private static String direction(String s){return s.contains("UPTREND")?"UP":s.contains("DOWNTREND")?"DOWN":"SIDEWAYS";}
}
