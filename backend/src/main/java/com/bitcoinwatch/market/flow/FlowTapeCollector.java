package com.bitcoinwatch.market.flow;

import com.bitcoinwatch.market.MarketDataProperties;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** Independent public feeds; never tied to browser selection. Seals only completed minutes. */
@Service
public class FlowTapeCollector implements SmartLifecycle {
    public record Health(String stream,String state,Instant connectedAt,Instant lastMessageAt,long duplicates,long invalidMessages,String source) { }
    private final FlowTapeStore store;private final ObjectMapper json;private final Clock clock;private final boolean enabled;
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final List<Feed> feeds=new ArrayList<>();private ScheduledExecutorService scheduler;private volatile boolean running;
    public FlowTapeCollector(FlowTapeStore store,ObjectMapper json,Clock marketDataClock,MarketDataProperties p){this.store=store;this.json=json;this.clock=marketDataClock;enabled=p.enabled();
        feeds.add(new Feed("BINANCE_SPOT","wss://data-stream.binance.vision/ws/btcusdt@aggTrade",null));
        feeds.add(new Feed("BINANCE_FUTURES","wss://fstream.binance.com/market/ws/btcusdt@aggTrade",null));
        feeds.add(new Feed("BYBIT_SPOT","wss://stream.bybit.com/v5/public/spot","publicTrade.BTCUSDT"));
        feeds.add(new Feed("BYBIT_FUTURES","wss://stream.bybit.com/v5/public/linear","publicTrade.BTCUSDT"));
        feeds.add(new Feed("BYBIT_LIQUIDATION","wss://stream.bybit.com/v5/public/linear","allLiquidation.BTCUSDT"));
    }
    public List<Health> health(){return feeds.stream().map(Feed::health).toList();}
    @Override public synchronized void start(){if(running||!enabled)return;running=true;scheduler=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("btc-flow-tape").factory());scheduler.scheduleWithFixedDelay(this::tick,5,5,TimeUnit.SECONDS);}
    private void tick(){for(var feed:feeds)try{feed.tick();}catch(RuntimeException failure){feed.storageFailure();}}
    @Override public synchronized void stop(){running=false;if(scheduler!=null)scheduler.shutdownNow();for(var f:feeds)f.close();}
    @Override public boolean isRunning(){return running;}
    final class Feed {
        final String name,url,topic;final Map<Instant,FlowTape.Bucket> buckets=new TreeMap<>();
        final LinkedHashMap<String,Instant> ids=new LinkedHashMap<>();
        WebSocket socket;boolean connecting,subscribed;String state="WAITING";
        Instant connected,lastMessage,lastTick,lastPing,nextConnect=Instant.EPOCH,sealed=Instant.EPOCH;int failures;long duplicates,invalid;
        Feed(String name,String url,String topic){this.name=name;this.url=url;this.topic=topic;}
        synchronized Health health(){return new Health(name,enabled?state:"DISABLED",connected,lastMessage,duplicates,invalid,url);}
        synchronized void tick(){
            if(!running)return;Instant now=clock.instant(),minute=now.truncatedTo(ChronoUnit.MINUTES);
            if(lastTick!=null&&Duration.between(lastTick,now).toSeconds()>20){markGap(lastTick,now,"SCHEDULER_GAP");buckets.values().forEach(b->b.gap=true);}
            lastTick=now;
            if(socket==null&&!connecting&&!now.isBefore(nextConnect)){connect();}
            if(socket!=null){
                if(lastMessage!=null&&now.isAfter(lastMessage.plusSeconds(45))){disconnect("STALE");}
                else if(lastPing==null||now.isAfter(lastPing.plusSeconds(18))){lastPing=now;var s=socket;
                    (topic==null?s.sendPing(ByteBuffer.wrap(new byte[]{1})):s.sendText("{\"op\":\"ping\"}",true)).exceptionally(e->{fail(s);return null;});}
            }
            buckets.computeIfAbsent(minute,k->new FlowTape.Bucket(name,k,!subscribed||connected==null||connected.isAfter(k)));
            if(!subscribed)buckets.get(minute).gap=true;
            var complete=buckets.values().stream().filter(b->!b.at.plusSeconds(75).isAfter(now)).toList();
            if(!complete.isEmpty()){
                store.save(complete.stream().map(b->b.finish(now)).toList());
                for(var b:complete){buckets.remove(b.at);if(b.at.isAfter(sealed))sealed=b.at;}
            }
            if(buckets.size()>10){markGap(buckets.keySet().iterator().next(),now,"BUFFER_LIMIT");buckets.clear();disconnect("BUFFER_LIMIT");}
            ids.entrySet().removeIf(e->e.getValue().isBefore(now.minusSeconds(180)));
        }
        private void connect(){
            connecting=true;state="CONNECTING";
            http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10)).buildAsync(URI.create(url),new Listener()).whenComplete((s,e)->{if(e!=null)synchronized(Feed.this){connecting=false;retry();}});
        }
        synchronized void fail(WebSocket s){if(s==socket)disconnect("CONNECTION_GAP");}
        private void retry(){state="RECONNECTING";nextConnect=clock.instant().plusSeconds(Math.min(120,5L*(1L<<Math.min(5,failures++))));}
        private void disconnect(String reason){
            subscribed=false;connecting=false;if(socket!=null)socket.abort();socket=null;
            buckets.values().forEach(b->b.gap=true);retry();state=reason;
        }
        synchronized void close(){subscribed=false;if(socket!=null)socket.abort();socket=null;state="STOPPED";}
        synchronized void storageFailure(){state="STORAGE_ERROR";buckets.values().forEach(b->b.gap=true);}
        private void markGap(Instant from,Instant through,String reason){store.gap(name,from.truncatedTo(ChronoUnit.MINUTES),through,clock.instant(),reason);}
        private synchronized void accept(WebSocket s,String text){
            if(!running||s!=socket)return;Instant now=clock.instant();lastMessage=now;
            try{
                var n=json.readTree(text);
                if(topic!=null&&n.has("op")){
                    if("subscribe".equals(n.path("op").asText())){
                        if(!n.path("success").asBoolean())throw new IllegalArgumentException("Subscription rejected");
                        subscribed=true;connected=now;failures=0;state="CONNECTED";
                    }return;
                }
                var parsed=FlowTape.parse(name,n,MarketFlowStore.hash(text));
                for(var t:parsed){
                    if(ids.containsKey(t.id())){duplicates++;continue;}
                    if(t.at().isAfter(now.plusSeconds(5)))throw new IllegalArgumentException("Future trade");
                    if(ids.size()>=250000)throw new IllegalArgumentException("Dedup capacity");
                    ids.put(t.id(),now);var minute=t.at().truncatedTo(ChronoUnit.MINUTES);
                    if(!minute.isAfter(sealed)||t.at().isBefore(now.minusSeconds(120))){markGap(minute,minute.plusSeconds(59),"LATE_EVENT");continue;}
                    var b=buckets.computeIfAbsent(minute,k->new FlowTape.Bucket(name,k,!subscribed||connected==null||connected.isAfter(k)));
                    b.add(t);
                }
            }catch(RuntimeException invalidPayload){invalid++;buckets.values().forEach(b->b.gap=true);disconnect("INVALID_PAYLOAD");}
        }
        final class Listener implements WebSocket.Listener {
            private final StringBuilder buffer=new StringBuilder();
            @Override public void onOpen(WebSocket s){synchronized(Feed.this){if(!running){s.abort();return;}socket=s;connecting=false;lastMessage=clock.instant();connected=lastMessage;subscribed=topic==null;state=subscribed?"CONNECTED":"SUBSCRIBING";if(subscribed)failures=0;
                if(topic!=null)s.sendText("{\"op\":\"subscribe\",\"args\":[\""+topic+"\"]}",true).exceptionally(e->{fail(s);return null;});}s.request(1);}
            @Override public CompletionStage<?> onText(WebSocket s,CharSequence data,boolean last){buffer.append(data);if(buffer.length()>2_000_000){buffer.setLength(0);fail(s);}else if(last){accept(s,buffer.toString());buffer.setLength(0);}s.request(1);return CompletableFuture.completedFuture(null);}
            @Override public CompletionStage<?> onPong(WebSocket s,ByteBuffer data){synchronized(Feed.this){if(s==socket)lastMessage=clock.instant();}s.request(1);return CompletableFuture.completedFuture(null);}
            @Override public CompletionStage<?> onClose(WebSocket s,int code,String reason){fail(s);return CompletableFuture.completedFuture(null);}
            @Override public void onError(WebSocket s,Throwable e){fail(s);}
        }
    }
}
