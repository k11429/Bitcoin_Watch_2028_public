package com.bitcoinwatch.market.flow;

import java.math.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import tools.jackson.databind.*;

/** Exchange-scoped BTC/USDT tape. No synthetic trades or cross-venue CVD totals. */
public final class FlowTape {
    public static final String VERSION="btc-tape-v1";
    public static final List<String> STREAMS=List.of("BINANCE_SPOT","BINANCE_FUTURES","BYBIT_SPOT","BYBIT_FUTURES","BYBIT_LIQUIDATION");
    public record Trade(String id, Instant at, boolean buy, BigDecimal btc, BigDecimal quote, boolean excluded) { }
    public record Minute(String stream, Instant minute, Instant availableAt, String status, long count,
            BigDecimal buyBtc, BigDecimal sellBtc, BigDecimal buyQuote, BigDecimal sellQuote,
            List<BigDecimal> largeBuy, List<BigDecimal> largeSell, BigDecimal excludedQuote, String eventHash, String version) { }
    public record Window(String stream, int hours, Instant from, Instant through, String status, int observedMinutes,
            int requiredMinutes, BigDecimal cvdBtc, BigDecimal cvdQuote, BigDecimal normalizedDelta,
            BigDecimal buyQuote, BigDecimal sellQuote, List<BigDecimal> largeBuy, List<BigDecimal> largeSell,
            BigDecimal excludedQuote, String inputHash) { }
    private static BigDecimal decimal(JsonNode n,String key){
        if(!n.hasNonNull(key))throw new IllegalArgumentException("Missing trade field");
        BigDecimal v=new BigDecimal(n.get(key).asText());
        if(v.signum()<=0||v.scale()>18||v.precision()>38)throw new IllegalArgumentException("Invalid trade value");
        return v;
    }
    public static List<Trade> parse(String stream,JsonNode n,String payloadHash){
        if(!STREAMS.contains(stream))throw new IllegalArgumentException("Unknown stream");
        var out=new ArrayList<Trade>();
        if(stream.startsWith("BINANCE")){
            if(!"aggTrade".equals(n.path("e").asText())||!"BTCUSDT".equals(n.path("s").asText())||!n.path("m").isBoolean()
                    ||!n.path("a").isIntegralNumber()||!n.path("T").isIntegralNumber()
                    ||stream.equals("BINANCE_FUTURES")&&n.has("st")&&n.path("st").asInt()!=1)throw new IllegalArgumentException("Invalid aggregate trade");
            var q=decimal(n,"q");var price=decimal(n,"p");var id=n.get("a").asText();var at=Instant.ofEpochMilli(n.get("T").asLong());boolean buy=!n.get("m").asBoolean();
            if(stream.equals("BINANCE_FUTURES")){
                if(!n.hasNonNull("nq"))throw new IllegalArgumentException("Unverified RPI scope");
                var normal=new BigDecimal(n.get("nq").asText());if(normal.signum()<0||normal.compareTo(q)>0||normal.scale()>18||normal.precision()>38)throw new IllegalArgumentException("Invalid normal quantity");
                if(normal.signum()>0)out.add(new Trade(id,at,buy,normal,normal.multiply(price),false));
                var rpi=q.subtract(normal);if(rpi.signum()>0)out.add(new Trade(id+":RPI",at,buy,rpi,rpi.multiply(price),true));
            }else out.add(new Trade(id,at,buy,q,q.multiply(price),false));
        }else{
            boolean liq=stream.equals("BYBIT_LIQUIDATION");
            if(!(liq?"allLiquidation.BTCUSDT":"publicTrade.BTCUSDT").equals(n.path("topic").asText())||!n.path("data").isArray())throw new IllegalArgumentException("Invalid Bybit topic");
            int row=0;
            for(var d:n.get("data")){
                if(!"BTCUSDT".equals(d.path("s").asText())||!Set.of("Buy","Sell").contains(d.path("S").asText())||!d.path("T").isIntegralNumber())throw new IllegalArgumentException("Invalid Bybit trade");
                String id=liq?payloadHash+":"+row:d.path("i").asText();
                if(id.isBlank()||id.length()>128)throw new IllegalArgumentException("Missing trade ID");
                var q=decimal(d,"v");out.add(new Trade(id,Instant.ofEpochMilli(d.get("T").asLong()),"Buy".equals(d.get("S").asText()),q,q.multiply(decimal(d,"p")),!liq&&(d.path("BT").asBoolean()||d.path("RPI").asBoolean())));row++;
            }
        }
        return List.copyOf(out);
    }
    public static final class Bucket {
        final String stream;final Instant at;boolean gap;long count;
        BigDecimal buy=BigDecimal.ZERO,sell=BigDecimal.ZERO,buyQ=BigDecimal.ZERO,sellQ=BigDecimal.ZERO,excluded=BigDecimal.ZERO;
        final BigDecimal[] largeBuy={BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO},largeSell={BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO};
        String chain="";
        public Bucket(String stream,Instant at,boolean gap){this.stream=stream;this.at=at;this.gap=gap;}
        public void add(Trade t){
            count++;chain=MarketFlowStore.hash(chain+"|"+t.id()+"|"+t.at()+"|"+t.buy()+"|"+t.btc().toPlainString()+"|"+t.quote().toPlainString()+"|"+t.excluded());
            if(t.excluded()){excluded=excluded.add(t.quote());return;}
            if(t.buy()){buy=buy.add(t.btc());buyQ=buyQ.add(t.quote());}else{sell=sell.add(t.btc());sellQ=sellQ.add(t.quote());}
            int tier=t.quote().compareTo(BigDecimal.valueOf(1000000))>=0?2:t.quote().compareTo(BigDecimal.valueOf(100000))>=0?1:t.quote().compareTo(BigDecimal.valueOf(10000))>=0?0:-1;
            if(tier>=0){var a=t.buy()?largeBuy:largeSell;a[tier]=a[tier].add(t.quote());}
        }
        public Minute finish(Instant available){return new Minute(stream,at,available,gap?"GAP":count==0?"NO_TRADES":"READY",count,buy,sell,buyQ,sellQ,List.of(largeBuy),List.of(largeSell),excluded,chain,VERSION);}
    }
    public static Window window(String stream,int hours,Instant end,Instant asOf,List<Minute> input,boolean invalidated){
        if(!STREAMS.contains(stream)||!List.of(1,4,24,72).contains(hours)||!end.equals(end.truncatedTo(ChronoUnit.MINUTES))||end.isAfter(asOf))throw new IllegalArgumentException("Invalid window");
        Instant from=end.minusSeconds(hours*3600L);var rows=new TreeMap<Instant,Minute>();boolean bad=invalidated;
        for(var m:input)if(m.stream().equals(stream)&&!m.minute().isBefore(from)&&m.minute().isBefore(end)&&!m.availableAt().isAfter(asOf)){
            if(rows.put(m.minute(),m)!=null||!m.minute().equals(m.minute().truncatedTo(ChronoUnit.MINUTES))||!VERSION.equals(m.version()))bad=true;
        }
        long good=rows.values().stream().filter(m->Set.of("READY","NO_TRADES").contains(m.status())).count();
        boolean ready=!bad&&rows.size()==hours*60&&good==rows.size();
        BigDecimal b=BigDecimal.ZERO,s=BigDecimal.ZERO,bq=BigDecimal.ZERO,sq=BigDecimal.ZERO,excluded=BigDecimal.ZERO;
        var lb=new BigDecimal[]{BigDecimal.ZERO,BigDecimal.ZERO,BigDecimal.ZERO};var ls=lb.clone();var hashes=new StringBuilder();
        for(var m:rows.values()){b=b.add(m.buyBtc());s=s.add(m.sellBtc());bq=bq.add(m.buyQuote());sq=sq.add(m.sellQuote());excluded=excluded.add(m.excludedQuote());
            for(int i=0;i<3;i++){lb[i]=lb[i].add(m.largeBuy().get(i));ls[i]=ls[i].add(m.largeSell().get(i));}hashes.append(m.minute()).append('|').append(m.eventHash()).append('|').append(m.status()).append(';');}
        var gross=bq.add(sq);String status=ready?(gross.signum()==0?"NO_TRADES":"READY"):bad||good<rows.size()?"GAP":"COLLECTING";
        return new Window(stream,hours,from,end,status,(int)good,hours*60,ready?b.subtract(s):null,ready?bq.subtract(sq):null,
                ready&&gross.signum()>0?bq.subtract(sq).divide(gross,8,RoundingMode.HALF_UP):null,ready?bq:null,ready?sq:null,
                ready?List.of(lb):List.of(),ready?List.of(ls):List.of(),ready?excluded:null,MarketFlowStore.hash(hashes.toString()));
    }
}
