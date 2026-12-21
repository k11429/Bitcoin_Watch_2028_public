package com.bitcoinwatch.analysis.timing;

import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Independent, fixed research hypothesis; neither a directional score nor an order recommendation. */
@Component
public final class RangeReboundEngine {
    public static final String VERSION="range-rebound-v1";
    private static final MathContext MC=MathContext.DECIMAL128;
    private static final BigDecimal ZERO=BigDecimal.ZERO, TWO=d("2"), HALF=d("0.5");
    private static final List<String> NOTES=List.of(
            "횡보장 반등은 독립 연구 가설이며 점수·수익 확률·자동 매매 지시가 아니에요. 추세 중에도 밴드를 따라 움직일 수 있어요.",
            "현재·직전 봉을 제외한 t−2까지 60개 봉으로 박스와 기준을 고정해요. 밴드는 마지막 20개 종가의 평균 ± 모집단 표준편차 2배예요.",
            "MA200·상위 주기·BTC Regime·Funding·온체인 값을 진입 조건에 합산하지 않아요. 종목별 수익성은 입증되지 않았어요.",
            "무효화선과 중심선은 신호 마감 기준 참고선이에요. 다음 시가 갭·비용 때문에 실제 체결 후 손익비와 손실은 달라질 수 있어요.",
            "과거 비교에서는 진입 신호의 중심선·무효화선을 고정하고 마감 후 다음 시가로 체결해요. 봉 중 손절이나 해당 선에서의 체결을 보장하지 않아요.");

    public record Check(String id,String label,boolean passed,String detail){}
    public record Metrics(BigDecimal price,BigDecimal previousClose,BigDecimal center,BigDecimal lower,BigDecimal upper,
            BigDecimal atr,BigDecimal normalizedSlope,BigDecimal efficiencyRatio,BigDecimal boxLow,BigDecimal boxHigh,
            BigDecimal boxWidthAtr,BigDecimal invalidation,BigDecimal roomRiskRatio,int rangeCrossings){}
    public record Result(String ruleVersion,String timeframe,Instant asOf,Instant candleThrough,String inputHash,
            String quality,String state,String title,Metrics metrics,List<Check> checks,List<String> blockers,List<String> notes){}

    public Result evaluate(String market,CandleTimeframe tf,List<TimingEngine.Bar> input,Instant at){
        if(!Set.of(CandleTimeframe.HOUR_4,CandleTimeframe.DAY_1,CandleTimeframe.WEEK_1).contains(tf))
            throw new IllegalArgumentException("지원하지 않는 횡보장 반등 분석 주기");
        if(input==null||input.stream().anyMatch(b->b==null||b.prices()==null||b.closeTime()==null||b.receivedAt()==null||b.prices().openTime()==null))
            return held(tf,at,null,hash(VERSION+"|"+market+"|"+tf+"|"+input),"원자료 시각 또는 가격 구조가 없어 계산을 보류해요.");
        var closed=input.stream().filter(b->b.closed()&&!b.closeTime().isAfter(at)&&!b.receivedAt().isAfter(at))
                .sorted(Comparator.comparing(b->b.prices().openTime())).toList();
        // Only the last 62 closed bars enter this hypothesis; earlier MA200 history is not a prerequisite.
        var bars=closed.subList(Math.max(0,closed.size()-62),closed.size());
        Instant through=bars.isEmpty()?null:bars.getLast().closeTime();
        String hash=hash(VERSION+"|"+market+"|"+tf+"|"+bars);
        if(bars.size()<62)return held(tf,at,through,hash,"횡보장 반등은 기준 60개와 이탈·회복 2개를 포함한 연속 마감 봉 62개가 필요해요.");
        for(int i=0;i<bars.size();i++){
            var b=bars.get(i);var p=b.prices();
            if(!valid(p)||!tf.floorOpenTime(p.openTime()).equals(p.openTime())||!tf.nextOpenTime(p.openTime()).equals(b.closeTime())
                    ||b.receivedAt().isBefore(p.openTime())||i>0&&!bars.get(i-1).closeTime().equals(p.openTime()))
                return held(tf,at,through,hash,"최근 62개 마감 봉의 UTC 경계·연속성·중복·OHLC·거래량·수신 시각을 확인할 수 없어 보류해요.");
        }
        Instant expected=tf.floorOpenTime(at.minusSeconds(tf==CandleTimeframe.HOUR_4?180:1800));
        if(through.isBefore(expected))return held(tf,at,through,hash,"최신 마감 봉이 오래되어 횡보장 반등 계산을 보류해요.");
        try{
            var original=calculate(tf,at,through,hash,bars);
            if(original.quality().equals("HELD"))return original;
            BigDecimal smallest=bars.stream().map(b->b.prices().low()).min(BigDecimal::compareTo).orElseThrow();
            int power=Math.min(1000,Math.max(1,4-(smallest.precision()-smallest.scale()-1)));
            var scaled=bars.stream().map(b->{var p=b.prices();return new TimingEngine.Bar(new PriceBar(p.openTime(),
                    p.open().scaleByPowerOfTen(power),p.high().scaleByPowerOfTen(power),p.low().scaleByPowerOfTen(power),
                    p.close().scaleByPowerOfTen(power),p.volume()),b.closeTime(),b.receivedAt(),b.closed());}).toList();
            var reference=calculate(tf,at,through,hash,scaled);
            if(!original.quality().equals(reference.quality())||!original.state().equals(reference.state())
                    ||!original.checks().stream().map(Check::passed).toList().equals(reference.checks().stream().map(Check::passed).toList()))
                return held(tf,at,through,hash,"가격 단위 확대 참조 계산과 조건·상태가 달라 정밀도 검증으로 보류해요. 원가격을 확대 가격으로 대체하지 않아요.");
            return original;
        }catch(ArithmeticException exception){return held(tf,at,through,hash,"가격 계산 정밀도 또는 비율 계산을 확인할 수 없어 보류해요.");}
    }

    private Result calculate(CandleTimeframe tf,Instant at,Instant through,String hash,List<TimingEngine.Bar> bars){
        var base=bars.subList(0,60).stream().map(TimingEngine.Bar::prices).toList();
        var previous=bars.get(60).prices();var current=bars.get(61).prices();
        BigDecimal center=mean(base,40,60),priorCenter=mean(base,30,50),mean60=mean(base,0,60);
        BigDecimal variance=ZERO;
        for(int i=40;i<60;i++){var delta=base.get(i).close().subtract(center,MC);variance=variance.add(delta.multiply(delta,MC),MC);}
        BigDecimal deviation=variance.divide(d("20"),MC).sqrt(MC),atr=atr(base);
        if(atr.signum()<=0||deviation.signum()<=0)return held(tf,at,through,hash,"기준 봉의 ATR 또는 표준편차가 0인 퇴화 입력이어서 반등 계산을 보류해요.");
        BigDecimal lower=center.subtract(deviation.multiply(TWO,MC),MC),upper=center.add(deviation.multiply(TWO,MC),MC);
        BigDecimal slope=center.subtract(priorCenter,MC).abs().divide(atr.multiply(d("10"),MC),MC),path=ZERO;
        for(int i=40;i<60;i++)path=path.add(base.get(i).close().subtract(base.get(i-1).close(),MC).abs(),MC);
        if(path.signum()==0)return held(tf,at,through,hash,"방향 효율의 가격 변화 합계가 0이어서 계산을 보류해요.");
        BigDecimal efficiency=base.get(59).close().subtract(base.get(39).close(),MC).abs().divide(path,MC);
        int crossings=0,lastSide=0;
        for(var p:base){int side=p.close().compareTo(mean60);if(side==0)continue;if(lastSide!=0&&side!=lastSide)crossings++;lastSide=side;}
        BigDecimal boxLow=base.stream().map(PriceBar::low).min(BigDecimal::compareTo).orElseThrow();
        BigDecimal boxHigh=base.stream().map(PriceBar::high).max(BigDecimal::compareTo).orElseThrow();
        BigDecimal width=boxHigh.subtract(boxLow,MC).divide(atr,MC),price=current.close();
        boolean slopePass=slope.compareTo(d("0.10"))<=0,efficiencyPass=efficiency.compareTo(d("0.35"))<=0,
                crossingsPass=crossings>=4,widthPass=width.compareTo(d("3"))>=0&&width.compareTo(d("12"))<=0;
        BigDecimal currentTr=trueRange(current,previous.close());
        boolean intact=price.compareTo(boxLow.subtract(atr.multiply(HALF,MC),MC))>=0
                &&price.compareTo(boxHigh.add(atr.multiply(HALF,MC),MC))<=0&&currentTr.compareTo(atr.multiply(d("2.5"),MC))<=0;
        boolean reentry=previous.close().compareTo(lower)<0&&price.compareTo(lower)>=0&&price.compareTo(previous.close())>0&&price.compareTo(center)<0;
        BigDecimal invalidation=previous.low().min(current.low()).subtract(atr.multiply(HALF,MC),MC);
        boolean validInvalidation=invalidation.signum()>0&&invalidation.compareTo(price)<0;
        BigDecimal roomRisk=validInvalidation?center.subtract(price,MC).divide(price.subtract(invalidation,MC),MC):ZERO;
        boolean roomPass=validInvalidation&&roomRisk.compareTo(BigDecimal.ONE)>=0;
        var checks=List.of(
                new Check("range-slope","평균 기울기",slopePass,"abs(MA20 − 10봉 전 MA20) / (10 × ATR14) ≤ 0.10 · 현재 "+display(slope)),
                new Check("range-efficiency","방향 효율",efficiencyPass,"마지막 20개 가격 변화의 절대 순변화 / 절대 변화 합 ≤ 0.35 · 현재 "+display(efficiency)),
                new Check("range-crossings","양방향 왕복",crossingsPass,"기준 60개 종가가 60개 평균을 위·아래로 교차한 횟수 ≥ 4 · 현재 "+crossings+"회. 평균과 같으면 직전 방향을 유지해요."),
                new Check("range-width","박스 폭",widthPass,"기준 60봉 최고 고가 − 최저 저가를 ATR14로 나눈 폭 3~12 · 현재 "+display(width)),
                new Check("range-intact","박스 범위 유지",intact,"현재 종가가 기준 저가 − 0.5 ATR ~ 고가 + 0.5 ATR 안이며 현재 True Range ≤ 2.5 ATR · 현재 TR/ATR "+display(currentTr.divide(atr,MC))),
                new Check("reentry","하단 이탈 후 회복",reentry,"직전 종가 < 고정 하단, 현재 종가 ≥ 하단, 직전 종가보다 상승, 고정 중심선보다 낮은 마감을 모두 확인해요."),
                new Check("room-risk","중심선까지 거리 여유",roomPass,"무효화선=min(직전 저가, 현재 저가) − 0.5 ATR는 양수·현재가 아래여야 해요. (중심선 − 현재가) / (현재가 − 무효화선) ≥ 1 · 현재 "+display(roomRisk)+". 실제 체결 손익비 보장이 아니에요."));
        boolean range=slopePass&&efficiencyPass&&crossingsPass&&widthPass;
        String state=!range?"NOT_APPLICABLE":!intact?"RANGE_BREAK":reentry&&roomPass?"BUY_REVIEW":"WAIT";
        String title=switch(state){case "NOT_APPLICABLE"->"박스권 조건 아님";case "RANGE_BREAK"->"박스 범위·변동폭 이탈";case "BUY_REVIEW"->"횡보장 하단 반등 검토";default->"박스 안 반등 확인 대기";};
        var blockers=new ArrayList<String>();
        checks.stream().filter(c->!c.passed()).forEach(c->blockers.add(c.label()+" 조건을 아직 충족하지 않았어요."));
        if(!validInvalidation)blockers.add("무효화 참고선이 양수이며 현재 종가보다 낮아야 새 진입을 검토할 수 있어요.");
        return new Result(VERSION,tf.code(),at,through,hash,"READY",state,title,
                new Metrics(price,previous.close(),center,lower,upper,atr,slope,efficiency,boxLow,boxHigh,width,invalidation,roomRisk,crossings),
                checks,List.copyOf(blockers),NOTES);
    }
    private static boolean valid(PriceBar p){
        if(p.open()==null||p.high()==null||p.low()==null||p.close()==null||p.volume()==null)return false;
        for(var value:List.of(p.open(),p.high(),p.low(),p.close(),p.volume()))
            if(!Double.isFinite(value.doubleValue())||Math.abs((long)value.scale())>1000||value.precision()>1000)return false;
        return p.open().signum()>0&&p.high().signum()>0&&p.low().signum()>0&&p.close().signum()>0&&p.volume().signum()>=0
                &&p.high().compareTo(p.low())>=0&&p.high().compareTo(p.open())>=0&&p.high().compareTo(p.close())>=0
                &&p.low().compareTo(p.open())<=0&&p.low().compareTo(p.close())<=0;
    }
    private static BigDecimal atr(List<PriceBar> bars){
        BigDecimal result=ZERO;
        for(int i=0;i<bars.size();i++){
            BigDecimal tr=i==0?bars.get(i).high().subtract(bars.get(i).low(),MC):trueRange(bars.get(i),bars.get(i-1).close());
            if(i<14){result=result.add(tr,MC);if(i==13)result=result.divide(d("14"),MC);}
            else result=result.multiply(d("13"),MC).add(tr,MC).divide(d("14"),MC);
        }
        return result;
    }
    private static BigDecimal trueRange(PriceBar bar,BigDecimal previous){return bar.high().subtract(bar.low(),MC)
            .max(bar.high().subtract(previous,MC).abs()).max(bar.low().subtract(previous,MC).abs());}
    private static BigDecimal mean(List<PriceBar> bars,int from,int through){BigDecimal sum=ZERO;for(int i=from;i<through;i++)sum=sum.add(bars.get(i).close(),MC);return sum.divide(BigDecimal.valueOf(through-from),MC);}
    private static Result held(CandleTimeframe tf,Instant at,Instant through,String hash,String reason){return new Result(VERSION,tf.code(),at,through,hash,"HELD","HELD","횡보장 반등 판단 보류",null,List.of(),List.of(reason),NOTES);}
    private static String display(BigDecimal value){return value.round(new MathContext(8)).stripTrailingZeros().toPlainString();}
    private static BigDecimal d(String value){return new BigDecimal(value);}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
}
