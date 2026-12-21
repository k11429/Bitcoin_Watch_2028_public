package com.bitcoinwatch.market.flow;
import static org.assertj.core.api.Assertions.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class FlowTapeTests {
    final JsonMapper json=JsonMapper.builder().build();
    final Instant end=Instant.parse("2026-09-23T00:00:00Z");
    String binance(boolean maker){return "{\"e\":\"aggTrade\",\"s\":\"BTCUSDT\",\"a\":42,\"T\":1,\"p\":\"100000\",\"q\":\"2\",\"nq\":\"1.5\",\"m\":"+maker+"}";}
    String bybit(String topic){return "{\"topic\":\""+topic+".BTCUSDT\",\"data\":[{\"s\":\"BTCUSDT\",\"S\":\"Buy\",\"T\":1,\"i\":\"a\",\"v\":\"1\",\"p\":\"90000\",\"BT\":false,\"RPI\":false}]}";}
    @Test void makerBuyerMeansTakerSell(){assertThat(FlowTape.parse("BINANCE_SPOT",json.readTree(binance(true)),"h").getFirst().buy()).isFalse();assertThat(FlowTape.parse("BINANCE_SPOT",json.readTree(binance(false)),"h").getFirst().buy()).isTrue();}
    @Test void futuresRpiSplitIsNotDoubleCounted(){var rows=FlowTape.parse("BINANCE_FUTURES",json.readTree(binance(false)),"h");var b=new FlowTape.Bucket("BINANCE_FUTURES",end,false);rows.forEach(b::add);var m=b.finish(end.plusSeconds(75));assertThat(m.buyBtc()).isEqualByComparingTo("1.5");assertThat(m.buyQuote()).isEqualByComparingTo("150000");assertThat(m.excludedQuote()).isEqualByComparingTo("50000");}
    @Test void wrongContractAndUnverifiedRpiFailClosed(){assertThatThrownBy(()->FlowTape.parse("BINANCE_FUTURES",json.readTree(binance(false).replace("\"nq\":\"1.5\",","")),"h")).isInstanceOf(IllegalArgumentException.class);assertThatThrownBy(()->FlowTape.parse("BINANCE_FUTURES",json.readTree(binance(false).replace("\"a\":42","\"a\":42,\"st\":2")),"h")).isInstanceOf(IllegalArgumentException.class);}
    @Test void bybitSideIsTakerForTradeAndLongSideForLiquidation(){assertThat(FlowTape.parse("BYBIT_SPOT",json.readTree(bybit("publicTrade")),"h").getFirst().buy()).isTrue();var liq=FlowTape.parse("BYBIT_LIQUIDATION",json.readTree(bybit("allLiquidation")),"h").getFirst();assertThat(liq.buy()).isTrue();assertThat(liq.quote()).isEqualByComparingTo("90000");}
    @Test void sameSequenceDoesNotCollapseDistinctTradeIds(){var n=json.readTree(bybit("publicTrade").replace("\"BT\":false","\"seq\":100,\"BT\":false"));var trades=FlowTape.parse("BYBIT_SPOT",n,"h");assertThat(trades.getFirst().id()).isEqualTo("a");}
    @Test void identicalLiquidationRowsHaveDifferentOrdinalIds(){var n=json.readTree(bybit("allLiquidation"));((tools.jackson.databind.node.ArrayNode)n.get("data")).add(n.get("data").get(0));var trades=FlowTape.parse("BYBIT_LIQUIDATION",n,"hash");assertThat(trades).hasSize(2);assertThat(trades.get(0).id()).isNotEqualTo(trades.get(1).id());}
    @Test void blockAndRpiAreExcluded(){var t=FlowTape.parse("BYBIT_SPOT",json.readTree(bybit("publicTrade").replace("\"RPI\":false","\"RPI\":true")),"h").getFirst();var b=new FlowTape.Bucket("BYBIT_SPOT",end,false);b.add(t);assertThat(b.finish(end).buyQuote()).isZero();assertThat(b.finish(end).excludedQuote()).isEqualByComparingTo("90000");}
    @Test void badSymbolSideAndQuantityAreRejected(){for(String bad:List.of(bybit("publicTrade").replace("BTCUSDT","ETHUSDT"),bybit("publicTrade").replace("Buy","Unknown"),bybit("publicTrade").replace("\"v\":\"1\"","\"v\":\"-1\"")))assertThatThrownBy(()->FlowTape.parse("BYBIT_SPOT",json.readTree(bad),"h")).isInstanceOf(IllegalArgumentException.class);}
    List<FlowTape.Minute> rows(int count,boolean gap){var rows=new ArrayList<FlowTape.Minute>();for(int i=0;i<count;i++){var b=new FlowTape.Bucket("BINANCE_SPOT",end.minusSeconds((60L-i)*60),gap&&i==1);b.add(new FlowTape.Trade("a"+i,b.at,true,BigDecimal.ONE,BigDecimal.valueOf(10000),false));rows.add(b.finish(end));}return rows;}
    @Test void fullWindowCountsQuantityNotUsdPriceEffect(){var w=FlowTape.window("BINANCE_SPOT",1,end,end,rows(60,false),false);assertThat(w.status()).isEqualTo("READY");assertThat(w.cvdBtc()).isEqualByComparingTo("60");assertThat(w.normalizedDelta()).isEqualByComparingTo("1");}
    @Test void gapMissingAndFutureReceiptNeverProduceZero(){assertThat(FlowTape.window("BINANCE_SPOT",1,end,end,rows(59,false),false).cvdBtc()).isNull();assertThat(FlowTape.window("BINANCE_SPOT",1,end,end,rows(60,true),false).status()).isEqualTo("GAP");assertThat(FlowTape.window("BINANCE_SPOT",1,end,end,rows(60,false),true).cvdBtc()).isNull();assertThatThrownBy(()->FlowTape.window("BINANCE_SPOT",1,end,end.minusSeconds(1),rows(60,false),false)).isInstanceOf(IllegalArgumentException.class);}
    @Test void allConnectedEmptyMinutesAreKnownNoTrades(){var rows=new ArrayList<FlowTape.Minute>();for(int i=0;i<60;i++)rows.add(new FlowTape.Bucket("BINANCE_SPOT",end.minusSeconds((60L-i)*60),false).finish(end));var w=FlowTape.window("BINANCE_SPOT",1,end,end,rows,false);assertThat(w.status()).isEqualTo("NO_TRADES");assertThat(w.cvdBtc()).isZero();assertThat(w.normalizedDelta()).isNull();}
    @Test void duplicateMinuteInvalidatesWindow(){var rows=new ArrayList<>(rows(60,false));rows.add(rows.getFirst());assertThat(FlowTape.window("BINANCE_SPOT",1,end,end,rows,false).status()).isEqualTo("GAP");}
    @Test void largeTradeBoundariesAreExclusive(){var b=new FlowTape.Bucket("BINANCE_SPOT",end,false);for(long q:List.of(9999L,10000L,100000L,1000000L))b.add(new FlowTape.Trade(""+q,end,true,BigDecimal.ONE,BigDecimal.valueOf(q),false));assertThat(b.finish(end).largeBuy()).containsExactly(BigDecimal.valueOf(10000),BigDecimal.valueOf(100000),BigDecimal.valueOf(1000000));}
}
