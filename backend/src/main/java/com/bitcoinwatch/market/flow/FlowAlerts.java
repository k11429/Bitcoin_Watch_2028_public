package com.bitcoinwatch.market.flow;

import java.time.*;
import java.util.*;
import com.bitcoinwatch.market.flow.MarketFlowEngine.*;

public final class FlowAlerts {
    public record Alert(String id,String assessmentId,String code,String severity,Instant createdAt,String message) { }
    public record Proposal(String code,String severity,String message) { }
    public static List<Proposal> evaluate(Assessment current,Assessment previous,Instant slot,Instant previousSlot,List<Alert> recent){
        var proposed=new ArrayList<Proposal>();
        boolean continuous=previous!=null&&previous.version().equals(current.version())&&previousSlot!=null&&previousSlot.equals(slot.minusSeconds(14400));
        if(continuous)for(var c:current.candidates())if(c.status().equals("MET")&&previous.candidates().stream().anyMatch(p->p.code().equals(c.code())&&p.status().equals("MET")))
            proposed.add(new Proposal(c.code(),c.code().contains("RISK")||c.code().equals("LEVERAGE_FLUSH")?"WARNING":"INFO",c.label()+" · 4시간 마감 두 회 연속 확인. 당시 근거를 확인해 주세요. 매매 권고가 아니에요."));
        var broken=current.evidence().stream().filter(e->e.id().equals("STRUCTURE_BROKEN")&&e.usable()).findFirst();
        var price=current.evidence().stream().filter(e->e.id().equals("PRICE_CHANGE_4H")&&e.usable()).findFirst();
        if(broken.isPresent()&&broken.get().value().intValue()==1&&price.isPresent()&&price.get().value().doubleValue()<=-3)
            proposed.add(new Proposal("URGENT_STRUCTURE_BREAK","URGENT","마감 4시간 가격 −3% 이하와 구조 훼손이 함께 확인됐어요. 긴급 구조 경고는 한 회 마감으로 기록하며 주문하지 않아요."));
        if(continuous&&previous.state().equals("INSUFFICIENT_DATA")&&!current.state().equals("INSUFFICIENT_DATA"))
            proposed.add(new Proposal("DATA_RECOVERED","DATA","국면 비교에 필요한 자료가 다시 확보됐어요. 이전 위험이 해소됐다는 의미는 아니에요."));
        return proposed.stream().filter(p->recent.stream().noneMatch(a->a.code().equals(p.code())&&a.severity().equals(p.severity())&&!a.createdAt().isBefore(current.asOf().minusSeconds(21600)))).toList();
    }
}
