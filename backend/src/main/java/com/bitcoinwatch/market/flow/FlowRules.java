package com.bitcoinwatch.market.flow;

import java.math.*;
import java.util.*;
import java.util.function.Predicate;
import static com.bitcoinwatch.market.flow.MarketFlowEngine.*;

/** Research thresholds are explicit/versioned, not fitted performance claims. */
public final class FlowRules {
    public static final String VERSION="market-flow-v2.0";
    public static Assessment evaluate(Assessment base,FlowFeatures f){
        if(f.end()==null||f.end().isAfter(base.asOf())||f.end().isBefore(base.asOf().minusSeconds(3700)))throw new IllegalArgumentException("Invalid flow feature endpoint");
        var e=new ArrayList<>(base.evidence().stream().filter(x->!Set.of("SPOT_CVD","FUTURES_CVD","LIQUIDATIONS","WHALE").contains(x.id())).toList());
        for(var w:f.windows()){
            boolean ready=Set.of("READY","NO_TRADES").contains(w.status())&&w.through().equals(f.end())&&w.observedMinutes()==w.requiredMinutes();
            e.add(new Evidence(w.stream()+"_"+w.hours()+"H",label(w.stream())+" · "+w.hours()+"시간",ready?"READY":w.status(),ready,
                    ready?w.cvdQuote():null,"USDT",null,w.from(),w.through(),base.asOf(),source(w.stream()),FlowTape.VERSION+":"+w.stream()+":BTCUSDT",
                    "확보 "+w.observedMinutes()+" / "+w.requiredMinutes()+"분. "+(w.stream().endsWith("LIQUIDATION")?"롱 청산 "+amount(w.buyQuote())+" / 숏 청산 "+amount(w.sellQuote())+" USDT. Buy는 롱 청산, Sell은 숏 청산이에요. 카드의 값은 롱−숏 차이이며 CVD가 아니에요. 수량×파산가격 추정액으로 실제 체결대금과 달라요.":"CVD=공격적 매수−공격적 매도. 정규화 델타="+Objects.toString(w.normalizedDelta(),"미확인")+". BTC 수량 CVD="+amount(w.cvdBtc())+". 거래소 간 합산하지 않아요.")
                    +" 대형 체결은 1만~10만 / 10만~100만 / 100만 USDT 이상, 매수="+w.largeBuy()+", 매도="+w.largeSell()+". Binance 현물은 단일 테이커 주문, 선물은 100ms 동일 가격/방향 집계(nq로 RPI 제외), Bybit는 공개 체결 단위예요. 규모 분포를 직접 비교하지 않아요. 제외 블록/RPI="+w.excludedQuote()+" USDT. 고래 신원은 확인하지 않아요. 입력 해시 "+w.inputHash()));
        }
        for(var x:f.features()) e.add(new Evidence(x.id(),featureLabel(x.id()),x.status(),x.ready(),x.value(),x.unit(),null,x.from(),x.through(),base.asOf(),"내부 검증 특징",x.basis(),x.basis()+" · 원자료 "+x.sourceIds().size()+"개"));
        var spotUp=spots(f,4,v->v>=.03,"복수 현물 4h 매수 우세 (각 델타 ≥ 0.03)");
        var spotWeak=spots(f,4,v->v<=0,"복수 현물 4h 매수 부진 (각 델타 ≤ 0)");
        var spotNonnegative=spots(f,4,v->v>=0,"복수 현물 4h 순매도 없음");
        var spotSelling=and("복수 현물 4h·24h 매도 지속",spots(f,4,v->v<=-.03,"4h 델타 ≤ −0.03"),spots(f,24,v->v<0,"24h 델타 < 0"));
        var up=check(f,"PRICE_CHANGE_4H",v->v>.5,"동일 4h 가격 +0.5% 초과");
        var etfPositive=etf(base,5,v->v>0,"ETF 최근 5거래일 순유입 양수");
        var etfNegative=etf(base,5,v->v<0,"ETF 최근 5거래일 순유출");
        var demand=etfImproving(base);
        var fundingNormal=either("검증 Funding 정상화 참고",check(f,"BINANCE_FUTURES_FUNDING_8H",v->Math.abs(v)<=.01,"Binance 확정 8h 요율 절댓값 ≤ 0.01%"),check(f,"BYBIT_FUNDING_8H",v->Math.abs(v)<=.01,"Bybit 확정 8h 요율 절댓값 ≤ 0.01%"));
        var oiFlat=bothOi(f,v->v<=0,"양 거래소 수량 OI 증가 없음");
        var high=new ArrayList<Condition>();
        for(String p:List.of("BINANCE_FUTURES","BYBIT"))high.add(and(p+" 파생 과열 동반",check(f,p+"_OI_4H",v->v>=2,"4h OI ≥ +2%"),check(f,p+"_OI_PERCENTILE",v->v>=90,"OI 90일 백분위 ≥ 90"),check(f,p+"_FUNDING_PERCENTILE",v->v>=90,"Funding 90일 백분위 ≥ 90"),check(f,p+"_FUNDING_POSITIVE_PERSISTENCE",v->v==1,"검증 양수 Funding 지속")));
        var supply=check(f,"EXTERNAL_SUPPLY_PRESSURE",v->v==1,"동일 정의의 공급 압력 증가 (관리자 출처 확인)");
        var candidates=List.of(
            candidate("SPOT_SUPPORTED_RALLY","현물 동반 상승",List.of(up,spotUp,etfPositive,demand),"현물 델타 악화·ETF 수요 둔화가 반증이에요. 현물 상승도 공급 위험과 공존할 수 있어요."),
            candidate("POST_BREAKOUT_CONSOLIDATION","돌파 후 가격 소화",List.of(check(f,"BREAKOUT_HELD",v->v==1,"직전 20봉 상단 돌파 후 2개 마감 유지"),check(f,"PRICE_CHANGE_4H",v->Math.abs(v)<=1,"4h 가격 변화 절댓값 ≤ 1%"),bothOi(f,v->Math.abs(v)<=1,"양 거래소 4h OI 변화 절댓값 ≤ 1%"),spotNonnegative),"돌파선 재이탈 또는 현물 매도 확대는 반증이에요."),
            candidate("HEALTHY_PULLBACK_CANDIDATE","건강한 조정 후보",List.of(check(f,"PRICE_CHANGE_4H",v->v>=-3&&v<=-.3,"4h 가격 −3%~−0.3% 조정"),check(f,"SUPPORT_HELD",v->v==1,"직전 20봉 하단 지지 유지"),oiFlat,fundingNormal,spotNonnegative,etfPositive),"가격 하락만 보고 건강한 조정으로 부르지 않아요. 지지 이탈·현물 순매도·수요 악화는 반증이에요."),
            candidate("LEVERAGE_BUILDUP_RISK","레버리지 확대 위험",List.of(either("한 거래소 이상 OI·Funding 과열 동반",high.toArray(Condition[]::new)),spotWeak),"90일 표본 부족이면 보류해요. 현물 수요 동반과 파생 과열 완화는 반증이에요."),
            candidate("SHORT_COVERING_CANDIDATE","숏커버링 후보",List.of(up,check(f,"BYBIT_OI_4H",v->v<-.5,"Bybit 4h OI −0.5% 미만"),liquidation(f,false),check(f,"BYBIT_FUNDING_8H",v->v<=0,"Bybit 검증 확정 Funding ≤ 0")),"Bybit 청산과 Bybit OI만 짝지어요. 현물 매수가 지속되면 숏커버링만이 동력이라고 단정하지 않아요."),
            candidate("LEVERAGE_FLUSH","레버리지 청산",List.of(check(f,"PRICE_CHANGE_4H",v->v<-1,"4h 가격 −1% 미만"),check(f,"BYBIT_OI_4H",v->v<-3,"Bybit 4h OI −3% 미만"),liquidation(f,true)),"현물 매도가 지속되면 청산이 끝났거나 건강한 조정이라고 해석하지 않아요."),
            candidate("DISTRIBUTION_RISK","분배 위험",List.of(check(f,"STRUCTURE_BROKEN",v->v==1,"돌파 실패 또는 지지 훼손"),spotSelling,either("ETF 유출 또는 확인된 공급 압력",etfNegative,supply)),"Funding 과열은 필수 조건이 아니에요. 지지 재탈환과 현물 수요 회복은 반증이에요."));
        var met=candidates.stream().filter(c->c.status().equals("MET")).map(Candidate::code).toList();
        boolean core= f.get("PRICE_CHANGE_4H").ready() && f.get("BINANCE_FUTURES_OI_4H").ready() && f.get("BYBIT_OI_4H").ready()
                && f.window("BINANCE_SPOT",4)!=null && "READY".equals(f.window("BINANCE_SPOT",4).status())
                && f.window("BYBIT_SPOT",4)!=null && "READY".equals(f.window("BYBIT_SPOT",4).status());
        String state=met.size()>1?"AMBIGUOUS":met.size()==1?met.getFirst():core?"AMBIGUOUS":"INSUFFICIENT_DATA";
        String driver=met.size()>1?"MIXED":met.contains("SPOT_SUPPORTED_RALLY")?"SPOT_SUPPORTED":met.contains("LEVERAGE_BUILDUP_RISK")?"LEVERAGE_EXPANSION":met.contains("SHORT_COVERING_CANDIDATE")?"SHORT_COVERING":"UNKNOWN";
        String pressure=met.contains("DISTRIBUTION_RISK")?"DISTRIBUTION_RISK":supply.status().equals("MET")||and("selling",spotSelling,etfNegative).status().equals("MET")?"INCREASING":supply.status().equals("NOT_MET")&&spotNonnegative.status().equals("MET")&&etfPositive.status().equals("MET")?"LOW":"UNKNOWN";
        int used=(int)e.stream().filter(Evidence::usable).count();
        return new Assessment(VERSION,base.asOf(),"BTC",state,base.priceStructure(),driver,pressure,used==0?"INSUFFICIENT":used==e.size()?"SUFFICIENT":"LIMITED",used,e.size(),base.candleThrough(),List.copyOf(e),candidates,base.etf(),
                List.of("v2.0 연구용 조건표예요. 검증된 수익률·성공 확률이 아니며 기존 세 매매 규칙/Signal 점수에 더하지 않아요.",
                        "수급·가격 변화·OI는 동일한 최신 마감 시간 경계의 4h 창이에요. ETF는 미국 거래일, Funding은 정산 회차로 별도 확인해요.",
                        "72시간 청산 기준선·90일 분포는 실제 수집 후 확보돼요. 과거 공백을 0으로 채우지 않아요. 원본 모든 체결은 보관하지 않고 1분 집계와 이벤트 해시를 보존해요.",
                        "대형 체결은 고래/기관 신원이 아니에요. 온체인은 관리자 확인 자료만 제한적으로 사용하며 엔티티 이동을 거래소 매도로 단정하지 않아요.",
                        "수급 국면 알림은 4시간 두 회 연속 조건 확인 후 앱 내 기록으로 제공해요. 외부 FCM·자동 주문은 실행하지 않아요."),false,false);
    }
    private static Candidate candidate(String code,String label,List<Condition> list,String counter){return new Candidate(code,label,and(label,list.toArray(Condition[]::new)).status(),list,counter);}
    static Condition and(String label,Condition... c){String state=Arrays.stream(c).anyMatch(x->x.status().equals("NOT_MET"))?"NOT_MET":Arrays.stream(c).anyMatch(x->x.status().equals("UNKNOWN"))?"UNKNOWN":"MET";return new Condition(label,state,Arrays.stream(c).map(x->x.label()+": "+x.status()+" · "+x.detail()).reduce((a,b)->a+"\n"+b).orElse(""));}
    static Condition either(String label,Condition... c){String state=Arrays.stream(c).anyMatch(x->x.status().equals("MET"))?"MET":Arrays.stream(c).anyMatch(x->x.status().equals("UNKNOWN"))?"UNKNOWN":"NOT_MET";return new Condition(label,state,Arrays.stream(c).map(x->x.label()+": "+x.status()+" · "+x.detail()).reduce((a,b)->a+"\n"+b).orElse(""));}
    private static Condition check(FlowFeatures f,String id,Predicate<Double> p,String label){var x=f.get(id);return new Condition(label,x.ready()?(p.test(x.value().doubleValue())?"MET":"NOT_MET"):"UNKNOWN",x.basis()+" · 현재 "+x.value()+" "+x.unit()+" · "+x.status());}
    private static Condition bothOi(FlowFeatures f,Predicate<Double> p,String label){return and(label,check(f,"BINANCE_FUTURES_OI_4H",p,"Binance OI"),check(f,"BYBIT_OI_4H",p,"Bybit OI"));}
    private static Condition spots(FlowFeatures f,int h,Predicate<Double> p,String label){var conditions=new ArrayList<Condition>();for(String s:List.of("BINANCE_SPOT","BYBIT_SPOT")){var w=f.window(s,h);boolean ready=w!=null&&"READY".equals(w.status())&&w.normalizedDelta()!=null;conditions.add(new Condition(s,ready?(p.test(w.normalizedDelta().doubleValue())?"MET":"NOT_MET"):"UNKNOWN",ready?w.normalizedDelta().toPlainString():"동일 창의 완전한 체결 이력 필요"));}return and(label,conditions.toArray(Condition[]::new));}
    private static Condition etf(Assessment b,int days,Predicate<Double> p,String label){var w=b.etf().windows().stream().filter(x->x.tradingDays()==days).findFirst().orElseThrow();return new Condition(label,w.status().equals("READY")?(p.test(w.netUsd().doubleValue())?"MET":"NOT_MET"):"UNKNOWN","Farside 전체 집계 · "+w.status()+" · "+w.netUsd()+" USD");}
    private static Condition etfImproving(Assessment b){var a=b.etf().windows().get(1);var c=b.etf().windows().get(3);boolean ready=a.status().equals("READY")&&c.status().equals("READY");return new Condition("ETF 최근 3거래일 일평균이 이전 17거래일보다 개선",ready?(a.netUsd().multiply(BigDecimal.valueOf(17)).compareTo(c.netUsd().subtract(a.netUsd()).multiply(BigDecimal.valueOf(3)))>0?"MET":"NOT_MET"):"UNKNOWN","동일 20거래일을 최근 3일과 이전 17일로 나눠 일평균 비교; 일수 차이로 총액을 직접 비교하지 않아요.");}
    private static Condition liquidation(FlowFeatures f,boolean longs){var a=f.window("BYBIT_LIQUIDATION",4);var b=f.window("BYBIT_LIQUIDATION",72);boolean ready=a!=null&&b!=null&&Set.of("READY","NO_TRADES").contains(a.status())&&Set.of("READY","NO_TRADES").contains(b.status());boolean hit=false;if(ready){var current=longs?a.buyQuote():a.sellQuote();var total=longs?b.buyQuote():b.sellQuote();hit=current.compareTo(BigDecimal.valueOf(1000000))>=0&&current.multiply(BigDecimal.valueOf(17)).compareTo(total.subtract(current).multiply(BigDecimal.valueOf(3)))>=0;}return new Condition((longs?"롱":"숏")+" 청산 추정액 ≥ 100만 USDT 및 이전 68h의 4h 환산 평균 ≥ 3배",ready?(hit?"MET":"NOT_MET"):"UNKNOWN","Bybit allLiquidation. 파산가격 기준 추정액; 완전한 72시간 자료가 필요해요.");}
    private static String label(String s){return switch(s){case "BINANCE_SPOT"->"Binance 현물 CVD";case "BINANCE_FUTURES"->"Binance 선물 CVD";case "BYBIT_SPOT"->"Bybit 현물 CVD";case "BYBIT_FUTURES"->"Bybit 선물 CVD";default->"Bybit 롱·숏 청산";};}
    private static String source(String s){return s.equals("BYBIT_LIQUIDATION")?"https://bybit-exchange.github.io/docs/v5/websocket/public/all-liquidation":s.startsWith("BYBIT")?"https://bybit-exchange.github.io/docs/v5/websocket/public/trade":s.equals("BINANCE_FUTURES")?"https://developers.binance.com/en/docs/catalog/core-trading-derivatives-trading-usd-s-m-futures/api/ws-streams/market":"https://developers.binance.com/docs/binance-spot-api-docs/web-socket-streams";}
    private static String amount(BigDecimal n){return n==null?"미확인":String.format(Locale.US,"%,.2f",n);}
    private static String featureLabel(String id){return switch(id){case "PRICE_CHANGE_4H"->"동일 구간 가격 변화";case "REFERENCE_PRICE"->"성과 평가 기준 가격";case "SUPPORT_HELD"->"범위 하단 유지";case "BREAKOUT_HELD"->"돌파 후 마감 유지";case "STRUCTURE_BROKEN"->"가격 구조 훼손";case "EXTERNAL_SUPPLY_PRESSURE"->"확인 입력 공급 압력";case "EXTERNAL_WHALE_BALANCE"->"엔티티 보정 고래 잔고";case "EXTERNAL_EXCHANGE_NETFLOW"->"거래소 순유입";case "EXTERNAL_LTH_REALIZED_PROFIT"->"장기보유자 실현이익";case "EXTERNAL_STH_SOPR"->"단기보유자 지출 수익 비율 SOPR";case "EXTERNAL_STH_REALIZED_PRICE"->"단기보유자 실현가격";case "EXTERNAL_INSTITUTION_HOLDINGS"->"기관 공시 보유량";case "EXTERNAL_BTC_KRW"->"확인 입력 국내 BTC 가격";case "EXTERNAL_BTC_USDT"->"확인 입력 해외 BTC 가격";case "EXTERNAL_USD_KRW"->"확인 입력 달러·원 환율";case "EXTERNAL_USDT_USD"->"확인 입력 USDT·달러 환율";case "KIMCHI_PREMIUM"->"환율 반영 국내 가격 프리미엄";default->id.replace("BINANCE_FUTURES_","Binance · ").replace("BYBIT_","Bybit · ").replace("OI_4H","4h OI 변화").replace("OI_PERCENTILE","OI 90일 백분위").replace("FUNDING_PERCENTILE","Funding 90일 백분위").replace("FUNDING_8H","확정 Funding 8h 환산").replace("FUNDING_POSITIVE_PERSISTENCE","양수 Funding 지속");};}
}
