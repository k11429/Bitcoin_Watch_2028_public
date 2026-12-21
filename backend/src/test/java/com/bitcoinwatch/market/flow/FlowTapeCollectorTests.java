package com.bitcoinwatch.market.flow;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import java.net.http.WebSocket;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

class FlowTapeCollectorTests {
    final AtomicReference<Instant> now=new AtomicReference<>(Instant.parse("2026-09-23T00:05:30Z"));
    final Clock clock=new Clock(){public ZoneId getZone(){return ZoneOffset.UTC;}public Clock withZone(ZoneId z){return this;}public Instant instant(){return now.get();}};
    FlowTapeStore store;FlowTapeCollector collector;FlowTapeCollector.Feed feed;WebSocket socket;
    @BeforeEach void setup(){store=mock(FlowTapeStore.class);var p=mock(MarketDataProperties.class);when(p.enabled()).thenReturn(true);collector=new FlowTapeCollector(store,JsonMapper.builder().build(),clock,p);ReflectionTestUtils.setField(collector,"running",true);feed=collector.new Feed("BINANCE_SPOT","wss://unused.example",null);socket=mock(WebSocket.class);feed.socket=socket;feed.subscribed=true;feed.connected=now.get().minusSeconds(300);feed.lastMessage=now.get();feed.lastPing=now.get();}
    void send(long id,Instant at){String body="{\"e\":\"aggTrade\",\"s\":\"BTCUSDT\",\"a\":"+id+",\"T\":"+at.toEpochMilli()+",\"p\":\"100000\",\"q\":\"1\",\"m\":false}";ReflectionTestUtils.invokeMethod(feed,"accept",socket,body);}
    @Test void replayedTradeIsNotCountedTwice(){send(1,now.get());send(1,now.get());send(2,now.get());assertThat(feed.duplicates).isEqualTo(1);assertThat(feed.buckets.values().iterator().next().count).isEqualTo(2);}
    @Test void lateEventAddsGapInsteadOfRewritingSealedAggregate(){send(1,now.get().minusSeconds(240));verify(store).gap(eq("BINANCE_SPOT"),any(),any(),eq(now.get()),eq("LATE_EVENT"));assertThat(feed.buckets).isEmpty();}
    @Test void connectionBegunDuringMinuteCannotClaimFullCoverage(){feed.connected=now.get();send(1,now.get());assertThat(feed.buckets.values().iterator().next().gap).isTrue();}
    @Test void wrongPayloadInvalidatesCurrentMinute(){send(1,now.get());ReflectionTestUtils.invokeMethod(feed,"accept",socket,"{\"e\":\"aggTrade\"}");assertThat(feed.subscribed).isFalse();assertThat(feed.invalid).isEqualTo(1);assertThat(feed.buckets.values().iterator().next().gap).isTrue();}
    @Test void pendingMinuteIsNotPublished(){send(1,now.get());feed.tick();verify(store,never()).save(any());}
    @Test void disconnectedOrStalledCollectorCannotPublishKnownZero(){send(1,now.get());feed.tick();now.set(now.get().plusSeconds(50));feed.tick();assertThat(feed.subscribed).isFalse();verify(store).gap(eq("BINANCE_SPOT"),any(),any(),eq(now.get()),eq("SCHEDULER_GAP"));}
    @Test void sealedMinutesAreRetainedIfStorageFails(){send(1,now.get());now.set(now.get().plusSeconds(60));feed.lastMessage=now.get();feed.lastPing=now.get();feed.lastTick=now.get();doThrow(new IllegalStateException()).when(store).save(any());assertThatThrownBy(feed::tick).isInstanceOf(IllegalStateException.class);assertThat(feed.buckets).hasSize(2);}
}
