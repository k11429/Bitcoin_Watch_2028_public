package com.bitcoinwatch.analysis.backtest;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.timing.TimingEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class BacktestDataStore {
    private final JdbcTemplate jdbc;
    public BacktestDataStore(JdbcTemplate jdbc){this.jdbc=jdbc;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,List<TimingEngine.Bar>> load(BacktestEngine.Request request,Instant at){
        request.validate(at);
        if(request.isAlt())throw new IllegalArgumentException("알트 과거 비교는 별도 장기 이력 준비 경로를 사용해야 해요.");
        Instant end=request.through().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if(end.isAfter(at))end=at;
        var input=new LinkedHashMap<String,List<TimingEngine.Bar>>();
        for(String tf:List.of(request.timeframe(),request.timeframe().equals("4h")?"1d":"1w").stream().distinct().toList()){
            var rows=jdbc.query("""
                SELECT open_time,close_time,open_price,high_price,low_price,close_price,base_volume,received_at
                FROM market_candles WHERE provider=? AND symbol=? AND timeframe=? AND closed=true
                AND close_time<=? AND received_at<=? ORDER BY open_time DESC LIMIT 12000
                """,(rs,n)->new TimingEngine.Bar(new PriceBar(rs.getTimestamp(1).toInstant(),rs.getBigDecimal(3),rs.getBigDecimal(4),
                    rs.getBigDecimal(5),rs.getBigDecimal(6),rs.getBigDecimal(7)),rs.getTimestamp(2).toInstant(),rs.getTimestamp(8).toInstant(),true),
                request.provider(),request.symbol(),CandleTimeframe.fromCode(tf).name(),Timestamp.from(end),Timestamp.from(at));
            Collections.reverse(rows);input.put(tf,List.copyOf(rows));
        }
        return Map.copyOf(input);
    }
}
