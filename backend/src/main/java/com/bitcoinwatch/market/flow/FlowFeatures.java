package com.bitcoinwatch.market.flow;

import java.math.*;
import java.time.*;
import java.util.*;

/** Frozen features/provenance for deterministic rule replay; no LLM-generated values. */
public record FlowFeatures(Instant end, List<FlowTape.Window> windows, List<Feature> features) {
    public FlowFeatures { windows=List.copyOf(windows);features=List.copyOf(features); }
    public record Feature(String id,String status,BigDecimal value,String unit,Instant from,Instant through,String basis,List<String> sourceIds) {
        public Feature {sourceIds=List.copyOf(sourceIds);}
        public boolean ready(){return status.equals("READY")&&value!=null;}
    }
    public Feature get(String id){return features.stream().filter(f->f.id().equals(id)).findFirst().orElse(new Feature(id,"MISSING",null,"",null,null,"미확인",List.of()));}
    public FlowTape.Window window(String stream,int hours){return windows.stream().filter(w->w.stream().equals(stream)&&w.hours()==hours).findFirst().orElse(null);}
    public static BigDecimal change(BigDecimal first,BigDecimal last){return first==null||last==null||first.signum()<=0?null:last.subtract(first).multiply(BigDecimal.valueOf(100)).divide(first,8,RoundingMode.HALF_UP);}
    public static Feature distribution(String id,BigDecimal current,List<Sample> input,Instant at,int minimum){
        var points=input.stream().filter(p->!p.availableAt().isAfter(at)&&p.at().isBefore(at)&&!p.at().isBefore(at.minusSeconds(90L*86400))).sorted(Comparator.comparing(Sample::at)).toList();
        boolean ready=current!=null&&points.size()>=minimum&&!points.getFirst().at().isAfter(at.minusSeconds(89L*86400));
        return new Feature(id,ready?"READY":"COLLECTING_90D",ready?BigDecimal.valueOf(points.stream().filter(p->p.value().compareTo(current)<=0).count()*100.0/points.size()).setScale(4,RoundingMode.HALF_UP):null,
                "percentile",at.minusSeconds(90L*86400),at,"이전 90일 유효 표본의 현재 값 이하 비율; 최소 "+minimum+"개·89일 이상 범위. 확보 "+points.size()+"개",points.stream().map(p->p.at().toString()).toList());
    }
    public record Sample(Instant at,Instant availableAt,BigDecimal value) { }
}
