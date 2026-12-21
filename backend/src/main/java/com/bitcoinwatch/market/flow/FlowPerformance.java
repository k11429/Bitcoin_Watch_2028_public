package com.bitcoinwatch.market.flow;

import java.math.*;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Forward observation, not an execution backtest. Entry strictly after availability. */
@Service
public class FlowPerformance {
    public record Bar(Instant openAt,BigDecimal open,BigDecimal high,BigDecimal low,BigDecimal close) { }
    public record Outcome(int days,String status,Instant from,Instant through,BigDecimal returnPercent,BigDecimal maePercent,BigDecimal mfePercent,BigDecimal dailyDcaPercent,String inputHash) { }
    public record Report(String assessmentId,Instant evaluatedAt,List<Outcome> outcomes,String interpretation) { }
    private final JdbcTemplate jdbc;private final Clock clock;
    public FlowPerformance(JdbcTemplate jdbc,Clock marketDataClock){this.jdbc=jdbc;this.clock=marketDataClock;}
    public Report evaluate(MarketFlowStore.Saved saved){
        Instant now=clock.instant(),start=saved.record().assessedAt().truncatedTo(ChronoUnit.HOURS).plusSeconds(3600);
        var rows=jdbc.query("SELECT open_time,open_price,high_price,low_price,close_price FROM market_candles WHERE provider='BINANCE_SPOT' AND symbol='BTCUSDT' AND timeframe='HOUR_1' AND closed=true AND open_time>=? AND open_time<? AND close_time<? AND received_at<=? ORDER BY open_time",
                (r,n)->new Bar(r.getTimestamp(1).toInstant(),r.getBigDecimal(2),r.getBigDecimal(3),r.getBigDecimal(4),r.getBigDecimal(5)),Timestamp.from(start),Timestamp.from(start.plusSeconds(30L*86400)),Timestamp.from(now),Timestamp.from(now));
        return new Report(saved.record().id(),now,List.of(7,14,30).stream().map(d->calculate(d,start,now,rows)).toList(),
                "평가가 실제 이용 가능했던 시각 이후 첫 정시의 현물 시가부터 관측해요. 7/14/30일 종가 수익률, 기간 최저/최고 MAE·MFE, 매일 같은 USD 금액 분할매수 비교입니다. 수수료·체결·차입·세금 없는 단순 관측으로 매매 전략 수익률/거짓 경보율/인과 효과가 아니에요. 과거 수급이 없는 기간의 성능을 소급 만들지 않아요. 규칙 조정은 별도 시간 분리 검증이 필요해요.");
    }
    static Outcome calculate(int days,Instant start,Instant now,List<Bar> input){
        Instant end=start.plusSeconds(days*86400L);var rows=input.stream().filter(b->!b.openAt().isBefore(start)&&b.openAt().isBefore(end)).sorted(Comparator.comparing(Bar::openAt)).toList();
        boolean complete=rows.size()==days*24;
        for(int i=0;i<rows.size();i++)if(!rows.get(i).openAt().equals(start.plusSeconds(i*3600L))||rows.get(i).open().signum()<=0)complete=false;
        if(now.isBefore(end)||!complete)return new Outcome(days,now.isBefore(end)?"NOT_MATURED":"GAP",start,end,null,null,null,null,null);
        var entry=rows.getFirst().open();var exit=rows.getLast().close();var low=rows.stream().map(Bar::low).min(Comparator.naturalOrder()).orElseThrow();var high=rows.stream().map(Bar::high).max(Comparator.naturalOrder()).orElseThrow();
        BigDecimal qty=BigDecimal.ZERO;for(int i=0;i<days;i++)qty=qty.add(BigDecimal.ONE.divide(rows.get(i*24).open(),MathContext.DECIMAL128));
        var dca=qty.multiply(exit).divide(BigDecimal.valueOf(days),MathContext.DECIMAL128).subtract(BigDecimal.ONE).multiply(BigDecimal.valueOf(100));
        return new Outcome(days,"READY",start,end,FlowFeatures.change(entry,exit),FlowFeatures.change(entry,low).min(BigDecimal.ZERO),FlowFeatures.change(entry,high).max(BigDecimal.ZERO),dca.setScale(8,RoundingMode.HALF_UP),MarketFlowStore.hash(rows.toString()));
    }
}
