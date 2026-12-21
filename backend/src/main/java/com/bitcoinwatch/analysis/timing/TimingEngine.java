package com.bitcoinwatch.analysis.timing;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Component;

/** Fixed, transparent price/volume hypothesis. Scores are neither probabilities nor personal orders. */
@Component
public class TimingEngine {
    public static final String VERSION="btc-timing-v1";
    private static final MathContext MC=MathContext.DECIMAL128;
    private final TechnicalIndicatorEngine indicators;
    public TimingEngine(TechnicalIndicatorEngine indicators){this.indicators=indicators;}
    public record Bar(PriceBar prices,Instant closeTime,Instant receivedAt,boolean closed){}
    public record Context(String timeframe,String status,Integer score,Instant candleThrough){}
    public record Part(String id,String label,int entry,int exit,String detail){}
    public record Metrics(BigDecimal price,BigDecimal ema20,BigDecimal rsi,BigDecimal previousRsi,
            BigDecimal macdHistogram,BigDecimal previousMacdHistogram,BigDecimal atr,BigDecimal volumeRatio,
            BigDecimal extensionAtr,BigDecimal priorLow,BigDecimal priorHigh,BigDecimal entryInvalidation){}
    public record Result(String ruleVersion,String timeframe,Instant asOf,Instant candleThrough,String inputHash,
            String quality,String state,String title,Integer score,Integer entryScore,Integer exitScore,Integer rawEntryScore,
            Context context,Metrics metrics,List<Part> parts,List<String> blockers,List<String> notes){}
    private static final List<String> NOTES=List.of(
        "매수·축소 근거를 별도로 계산한 가격·거래량 연구 규칙이에요. 점수는 수익 확률이 아니에요.",
        "4시간은 일간, 일간은 주간 방향을 확인해요. 주간은 자체 방향을 확인하며 별도 월간 근거로 취급하지 않아요.",
        "마감 봉에서만 평가해요. 보유 수량·평균단가·거시 위험·체결 비용은 이 점수 밖이며 개인 투자 기준을 함께 확인해 주세요.",
        "추세 방향 규칙과 다른 질문을 다루는 매매 시점 규칙이며 수익성 우위는 아직 검증되지 않았어요.");
    public Result evaluate(String market,CandleTimeframe tf,List<Bar> input,Context context,Instant at) {
        if(!Set.of(CandleTimeframe.HOUR_4,CandleTimeframe.DAY_1,CandleTimeframe.WEEK_1).contains(tf))throw new IllegalArgumentException("지원하지 않는 분석 주기");
        var closed=input.stream().filter(b->b.closed()&&!b.closeTime().isAfter(at)&&!b.receivedAt().isAfter(at))
                .sorted(Comparator.comparing(b->b.prices().openTime())).toList();
        var bars=closed.subList(Math.max(0,closed.size()-250),closed.size());
        Instant through=bars.isEmpty()?null:bars.getLast().closeTime();
        String hash=hash(VERSION+"|"+market+"|"+tf+"|"+bars+"|"+context);
        boolean valid=bars.size()>=201;
        for(int i=0;i<bars.size();i++){
            var b=bars.get(i);var p=b.prices();
            if(!tf.floorOpenTime(p.openTime()).equals(p.openTime())||!tf.nextOpenTime(p.openTime()).equals(b.closeTime())
                    ||p.low().signum()<=0||p.open().signum()<=0||p.close().signum()<=0||p.volume().signum()<0
                    ||p.high().compareTo(p.low())<0||p.high().compareTo(p.open())<0||p.high().compareTo(p.close())<0
                    ||p.low().compareTo(p.open())>0||p.low().compareTo(p.close())>0
                    ||i>0&&!bars.get(i-1).closeTime().equals(p.openTime()))valid=false;
        }
        Instant expected=tf.floorOpenTime(at.minusSeconds(tf==CandleTimeframe.HOUR_4?180:1800));
        if(through==null||through.isBefore(expected))valid=false;
        if(!valid)return held(tf,at,through,hash,context,"연속되고 유효한 최신 마감 봉 201개가 필요해요. 미래 수신·진행 봉은 제외해요.");
        var prices=bars.stream().map(Bar::prices).toList();
        var previousPrices=prices.subList(0,prices.size()-1);
        var now=indicators.calculate(prices);var before=indicators.calculate(previousPrices);
        if(now.atr14()==null||now.atr14().signum()<=0||now.rsi14()==null||before.rsi14()==null
                ||now.macdHistogram()==null||before.macdHistogram()==null||before.volumeMa20()==null||before.volumeMa20().signum()<=0)
            return held(tf,at,through,hash,context,"변동폭·모멘텀·거래량의 필수 값이 없어 시점 계산을 보류해요.");
        var last=prices.getLast();var prev=previousPrices.getLast();var atr=now.atr14();var price=last.close();
        var lookback=previousPrices.subList(previousPrices.size()-20,previousPrices.size());
        var priorLow=lookback.stream().map(PriceBar::low).min(BigDecimal::compareTo).orElseThrow();
        var priorHigh=lookback.stream().map(PriceBar::high).max(BigDecimal::compareTo).orElseThrow();
        var volumeRatio=ratio(last.volume(),before.volumeMa20());
        var extension=ratio(price.subtract(now.ema20()),atr);
        boolean rsiUp=now.rsi14().compareTo(before.rsi14())>0,rsiDown=now.rsi14().compareTo(before.rsi14())<0;
        boolean macdUp=now.macdHistogram().compareTo(before.macdHistogram())>0,macdDown=now.macdHistogram().compareTo(before.macdHistogram())<0;
        boolean nearPullback=prices.subList(prices.size()-3,prices.size()).stream()
                .anyMatch(p->p.low().compareTo(before.ema20().add(atr.multiply(d("0.5"))))<=0
                    &&p.high().compareTo(before.ema20().subtract(atr.multiply(d("0.5"))))>=0
                    ||p.low().subtract(priorLow).abs().compareTo(atr.multiply(d("0.5")))<=0);
        boolean breakout=price.compareTo(priorHigh)>0&&volumeRatio.compareTo(d("1.2"))>=0;
        boolean reclaim=price.compareTo(now.ema20())>0&&prev.close().compareTo(before.ema20())<=0
                ||nearPullback&&price.compareTo(prev.high())>0;
        boolean confirmation=reclaim||breakout;
        boolean setup=nearPullback||breakout;
        boolean extended=extension.compareTo(d("2"))>0||now.rsi14().compareTo(d("70"))>=0
                ||last.high().subtract(last.low()).compareTo(atr.multiply(d("2.5")))>0;
        boolean breakdown=price.compareTo(priorLow)<0;
        boolean emaLost=price.compareTo(now.ema20())<0&&prev.close().compareTo(before.ema20())>=0;
        boolean belowWeak=price.compareTo(now.ema20())<0&&price.compareTo(now.ma60())<0&&price.compareTo(prev.close())<0;
        boolean sellVolume=price.compareTo(prev.close())<0&&volumeRatio.compareTo(d("1.2"))>=0;
        boolean rejection=last.high().compareTo(priorHigh.subtract(atr.multiply(d("0.25"))))>=0
                &&price.compareTo(priorHigh)<0&&price.compareTo(last.open())<0&&price.compareTo(prev.close())<0;
        boolean exhaustion=(before.rsi14().compareTo(d("70"))>=0&&rsiDown&&price.compareTo(prev.low())<0)||rejection;
        var parts=new ArrayList<Part>();
        parts.add(new Part("location","눌림·돌파 위치",setup?25:0,0,"EMA20 또는 직전 20봉 저점 부근 0.5 ATR 이내의 접촉, 또는 거래량 동반 직전 20봉 고점 돌파: 진입 +25."));
        parts.add(new Part("confirmation","회복 마감 확인",confirmation?25:0,0,"EMA20 재돌파, 눌림 후 직전 봉 고가 회복, 또는 거래량 동반 20봉 고점 돌파: 진입 +25."));
        int momentumEntry=rsiUp&&now.rsi14().compareTo(d("35"))>=0&&now.rsi14().compareTo(d("70"))<0?(macdUp?25:10):(macdUp?10:0);
        parts.add(new Part("momentum","RSI·MACD 변화",momentumEntry,rsiDown&&macdDown?20:rsiDown||macdDown?10:0,"RSI 회복(35 이상·70 미만)과 MACD 히스토그램 개선을 한 묶음으로 +25, 한쪽만 +10. 두 값 약화는 축소 +20, 한쪽은 +10."));
        parts.add(new Part("volume","거래량 확인",price.compareTo(prev.close())>0&&volumeRatio.compareTo(BigDecimal.ONE)>=0?15:0,sellVolume?15:0,"진입: 상승 마감과 직전 20봉 평균 이상 거래량 +15. 축소: 하락 마감과 평균 1.2배 이상 거래량 +15."));
        parts.add(new Part("room","위쪽 가격 여유",breakout||priorHigh.subtract(price).compareTo(atr.multiply(d("1.5")))>=0?10:0,0,"직전 20봉 고점까지 1.5 ATR 이상 여유 또는 확인된 고점 돌파: 진입 +10. 예상 수익률이나 목표가가 아니에요."));
        parts.add(new Part("breakdown","지지·평균선 이탈",0,(breakdown?40:0)+(emaLost?20:belowWeak?15:0),"직전 20봉 저점 이탈 +40. EMA20 하향 재돌파 +20, 또는 EMA20·MA60 아래에서 하락 마감 +15."));
        parts.add(new Part("exhaustion","과열 후 약화·저항 반응",0,exhaustion?25:0,"직전 RSI 70 이상 후 약화하며 직전 저가 이탈, 또는 직전 20봉 고점 부근의 하락 반응: 축소 +25. 과열만으로 매도하지 않아요."));
        var blockers=new ArrayList<String>();
        if(!contextReady(context,tf,at))blockers.add("확인할 상위 방향 자료가 부족하거나 오래되어 진입을 보류해요.");
        else if(context.score()<40)blockers.add("확인 주기의 하락 방향이 우세해 진입을 대기해요.");
        if(extended)blockers.add("EMA20에서 2 ATR 초과 이격, RSI 70 이상 또는 봉 변동폭 2.5 ATR 초과로 추격을 대기해요.");
        if(!setup)blockers.add("눌림 또는 거래량 동반 돌파 위치가 아직 확인되지 않았어요.");
        if(!confirmation)blockers.add("회복을 확인하는 마감 조건을 기다려요.");
        if(price.compareTo(now.ema20())<0)blockers.add("마감 가격이 EMA20 아래여서 진입을 대기해요.");
        if(breakdown)blockers.add("직전 20봉 저점 이탈로 새 진입을 제한해요.");
        int raw=parts.stream().mapToInt(Part::entry).sum(),entry=blockers.isEmpty()?raw:Math.min(raw,49);
        int exit=Math.min(100,parts.stream().mapToInt(Part::exit).sum());
        boolean entryCandidate=entry>=70,reduce=exit>=60&&(breakdown||emaLost&&sellVolume),profit=exit>=50&&exhaustion;
        String state=entryCandidate&&(reduce||profit)?"CONFLICT":reduce?"REDUCE_REVIEW":profit?"PROFIT_REVIEW":entryCandidate?"BUY_REVIEW":extended?"CHASE_WAIT":"WAIT";
        String title=switch(state){case "CONFLICT"->"진입·축소 근거 충돌";case "REDUCE_REVIEW"->"보유 물량 위험 축소 검토";case "PROFIT_REVIEW"->"이익 중인 매매 물량 익절 검토";case "BUY_REVIEW"->"매수 시점 검토";case "CHASE_WAIT"->"추격 매수 대기";default->"시점 확인 대기";};
        if(state.equals("WAIT")&&blockers.isEmpty())blockers.add("진입 근거 70점 또는 축소의 가격 확인 조건을 아직 충족하지 않았어요.");
        if(state.equals("CONFLICT"))blockers.add("상반된 근거가 함께 있어 거래 결론을 대기해요.");
        var recentLow=prices.subList(prices.size()-3,prices.size()).stream().map(PriceBar::low).min(BigDecimal::compareTo).orElseThrow();
        var metrics=new Metrics(price,now.ema20(),now.rsi14(),before.rsi14(),now.macdHistogram(),before.macdHistogram(),atr,volumeRatio,extension,priorLow,priorHigh,recentLow.subtract(atr.multiply(d("0.25"))).max(BigDecimal.ZERO));
        return new Result(VERSION,tf.code(),at,through,hash,"READY",state,title,(int)Math.round(50+(entry-exit)/2.0),entry,exit,raw,context,metrics,List.copyOf(parts),List.copyOf(blockers),NOTES);
    }
    private boolean contextReady(Context c,CandleTimeframe tf,Instant at){
        String expected=tf==CandleTimeframe.HOUR_4?"1d":"1w";
        if(c==null||!expected.equals(c.timeframe())||!Set.of("READY","PARTIAL").contains(c.status())||c.score()==null||c.score()<0||c.score()>100||c.candleThrough()==null||c.candleThrough().isAfter(at))return false;
        return !c.candleThrough().isBefore(CandleTimeframe.fromCode(expected).floorOpenTime(at.minusSeconds(1800)));
    }
    private Result held(CandleTimeframe tf,Instant at,Instant through,String hash,Context context,String reason){
        return new Result(VERSION,tf.code(),at,through,hash,"HELD","HELD","시점 판단 보류",null,null,null,null,context,null,List.of(),List.of(reason),NOTES);
    }
    private static BigDecimal ratio(BigDecimal a,BigDecimal b){return a.divide(b,MC);}
    private static BigDecimal d(String value){return new BigDecimal(value);}
    private static String hash(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
