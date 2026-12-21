package com.bitcoinwatch.analysis.backtest;
import com.bitcoinwatch.analysis.*;
import com.bitcoinwatch.analysis.structure.*;
import com.bitcoinwatch.analysis.timing.*;
import com.bitcoinwatch.market.candle.*;
import java.math.BigDecimal;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import tools.jackson.databind.json.JsonMapper;

/** Explicit operator tool; never invoked by application startup or the automated test suite. */
public class BacktestHistoryTool {
 public static void main(String[] args)throws Exception{
  var mapper=JsonMapper.builder().build();
  try(var connection=DriverManager.getConnection("jdbc:postgresql://127.0.0.1:5432/bitcoin_watch",System.getenv("BACKTEST_DB_USER"),System.getenv("BACKTEST_DB_PASSWORD"))){
   if(args[0].equals("import")){
    connection.setAutoCommit(false);
    try{
     int inserted=0;
     try(var statement=connection.prepareStatement("""
      INSERT INTO market_candles(provider,symbol,timeframe,open_time,close_time,open_price,high_price,low_price,close_price,base_volume,quote_volume,closed,source,event_time,received_at)
      VALUES(?,?,?,?,?,?,?,?,?,?,?,true,'REST',?,?) ON CONFLICT(provider,symbol,timeframe,open_time) DO NOTHING
      """)){
      for(String provider:List.of("UPBIT","BINANCE_SPOT"))for(String tf:List.of("4h","1d","1w")){
       Path file=Path.of(args[1],provider+"-"+tf+".json");
       var rows=mapper.readValue(Files.readString(file),CandleData[].class);
       if(rows.length<200)throw new IllegalArgumentException("Incomplete history");
       // Use the deterministic contiguous suffix; never interpolate a missing exchange candle.
       int suffix=0;for(int i=1;i<rows.length;i++)if(!rows[i-1].closeTime().equals(rows[i].openTime()))suffix=i;
       if(suffix>0){System.out.println("Excluded history before last source gap: "+file.getFileName()+" usableFrom="+rows[suffix].openTime());rows=Arrays.copyOfRange(rows,suffix,rows.length);}
       if(rows.length<202)throw new IllegalArgumentException("Insufficient contiguous history");
       for(var c:rows){
        if(!c.provider().name().equals(provider)||!c.timeframe().code().equals(tf)||!c.symbol().equals(provider.equals("UPBIT")?"KRW-BTC":"BTCUSDT")
          ||!c.closed()||c.closeTime().isAfter(Instant.now())||c.receivedAt().isAfter(Instant.now())||c.source()!=CandleSource.REST)throw new IllegalArgumentException("Invalid history metadata");
       }
       if(!BacktestEngine.valid(Arrays.stream(rows).map(c->new TimingEngine.Bar(new PriceBar(c.openTime(),c.openPrice(),c.highPrice(),c.lowPrice(),c.closePrice(),c.baseVolume()),c.closeTime(),c.receivedAt(),true)).toList(),CandleTimeframe.fromCode(tf)))throw new IllegalArgumentException("Gapped history");
       for(var c:rows){
        statement.setString(1,provider);statement.setString(2,c.symbol());statement.setString(3,c.timeframe().name());
        statement.setTimestamp(4,Timestamp.from(c.openTime()));statement.setTimestamp(5,Timestamp.from(c.closeTime()));
        statement.setBigDecimal(6,c.openPrice());statement.setBigDecimal(7,c.highPrice());statement.setBigDecimal(8,c.lowPrice());statement.setBigDecimal(9,c.closePrice());
        statement.setBigDecimal(10,c.baseVolume());statement.setBigDecimal(11,c.quoteVolume());statement.setTimestamp(12,Timestamp.from(c.eventTime()));statement.setTimestamp(13,Timestamp.from(c.receivedAt()));statement.addBatch();
       }
       for(int count:statement.executeBatch())if(count>0)inserted+=count;
       System.out.println("Validated "+file.getFileName()+" rows="+rows.length);
      }
     }
     connection.commit();System.out.println("Inserted missing historical rows="+inserted+"; existing rows unchanged");
    }catch(Exception e){connection.rollback();throw e;}
   }else if(args[0].equals("run")){
    connection.setReadOnly(true);connection.setAutoCommit(false);connection.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
    var data=new BacktestDataStore(new JdbcTemplate(new SingleConnectionDataSource(connection,true)));
    var engine=new BacktestEngine(new TimingEngine(new TechnicalIndicatorEngine()),new TrendStateEngine());
    Path out=Path.of(args[1]);Files.createDirectories(out);
    Instant at=Instant.now();
    for(String provider:List.of("UPBIT","BINANCE_SPOT"))for(String tf:List.of("4h","1d","1w")){
     var request=new BacktestEngine.Request(provider,provider.equals("UPBIT")?"KRW-BTC":"BTCUSDT",tf,LocalDate.of(2022,1,1),at.atZone(ZoneOffset.UTC).toLocalDate(),new BigDecimal("0.05"),new BigDecimal("0.02"));
     var source=data.load(request,at);long start=System.nanoTime();
     Files.writeString(out.resolve(provider+"-"+tf+"-source.json"),mapper.writeValueAsString(source));
     var report=engine.run(request,source,at);
     Files.writeString(out.resolve(provider+"-"+tf+"-report.json"),mapper.writeValueAsString(report));
     var timingSource=new LinkedHashMap<String,List<TrendStateEngine.Candle>>();
     source.forEach((k,rows)->timingSource.put(k,rows.stream().map(b->new TrendStateEngine.Candle(b.prices(),b.closeTime(),b.closed(),b.receivedAt())).toList()));
     System.out.println(provider+" "+tf+" "+report.status()+" bars="+report.evaluatedBars()+" seconds="+Duration.ofNanos(System.nanoTime()-start).toSeconds());
     for(var s:report.strategies())System.out.printf(Locale.ROOT,"  %s return=%.4f drawdown=%.4f trades=%d wins=%d%n",s.id(),s.returnPercent(),s.maxDrawdownPercent(),s.completedTrades(),s.wins());
    }
    connection.rollback();
   }else throw new IllegalArgumentException("Use import or run");
  }
 }
}
