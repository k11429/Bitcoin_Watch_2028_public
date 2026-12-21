package com.bitcoinwatch.market.flow;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class FlowTapeStore {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public FlowTapeStore(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    @Transactional public void save(List<FlowTape.Minute> minutes){
        for(var m:minutes){var payload=json.writeValueAsString(m);
            if(jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_minute WHERE stream=? AND minute_at=?",Integer.class,m.stream(),ts(m.minute()))==0)
                jdbc.update("INSERT INTO market_flow_minute VALUES (?,?,?,?,?,?)",m.stream(),ts(m.minute()),ts(m.availableAt()),m.status(),MarketFlowStore.hash(payload),payload);
        }
    }
    public void gap(String stream,Instant from,Instant through,Instant at,String reason){
        jdbc.update("INSERT INTO market_flow_gap VALUES (?,?,?,?,?,?)",UUID.randomUUID().toString(),stream,ts(from),ts(through),ts(at),reason);
    }
    public List<FlowTape.Minute> minutes(String stream,Instant from,Instant through,Instant asOf){
        return jdbc.query("SELECT payload_json FROM market_flow_minute WHERE stream=? AND minute_at>=? AND minute_at<? AND available_at<=? ORDER BY minute_at",
                (r,n)->json.readValue(r.getString(1),FlowTape.Minute.class),stream,ts(from),ts(through),ts(asOf));
    }
    public List<FlowTape.Window> windows(Instant end,Instant asOf){
        var result=new ArrayList<FlowTape.Window>();
        for(String stream:FlowTape.STREAMS){var rows=minutes(stream,end.minusSeconds(72*3600),end,asOf);
            for(int h:List.of(1,4,24,72)){
                boolean gap=jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_gap WHERE stream=? AND from_at<? AND through_at>=? AND available_at<=?",Integer.class,
                        stream,ts(end),ts(end.minusSeconds(h*3600L)),ts(asOf))>0;
                result.add(FlowTape.window(stream,h,end,asOf,rows,gap));
            }
        }
        return List.copyOf(result);
    }
    private static Timestamp ts(Instant i){return Timestamp.from(i);}
}
