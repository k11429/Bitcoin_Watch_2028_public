package com.bitcoinwatch.market.flow;

import com.bitcoinwatch.analysis.regime.CompositeRegimeService;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.derivatives.FundingQuoteService;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.*;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Service;

@Service
public class MarketFlowService implements SmartLifecycle {
    private final CompositeRegimeService regime;
    private final FundingQuoteService quotes;
    private final MarketFlowStore store;
    private final MarketFlowEngine engine;
    private final Clock clock;
    private final FlowFeatureService features;
    private final FlowTapeCollector tape;
    private final boolean enabled;
    private volatile boolean running;
    private volatile String collectorStatus="WAITING";
    private volatile Instant lastRecordedAt;
    private ScheduledExecutorService worker;
    public MarketFlowService(CompositeRegimeService regime,FundingQuoteService quotes,MarketFlowStore store,
            MarketFlowEngine engine,Clock marketDataClock,MarketDataProperties properties,FlowFeatureService features,FlowTapeCollector tape) {
        this.regime=regime;this.quotes=quotes;this.store=store;this.engine=engine;this.clock=marketDataClock;this.enabled=properties.enabled();
        this.features=features;this.tape=tape;
    }
    public record Report(MarketFlowEngine.Assessment current,List<MarketFlowStore.History> history,String collectorStatus,Instant lastRecordedAt,
            List<FlowTapeCollector.Health> streams,List<FlowAlerts.Alert> alerts) { }
    public MarketFlowEngine.Inputs capture() {
        var c=regime.context();
        var retained=new java.util.LinkedHashMap<String,com.bitcoinwatch.market.derivatives.FundingQuoteStore.State>();
        quotes.capture().forEach((provider,state)->{
            if((state.attemptedAt()==null||!state.attemptedAt().isAfter(c.asOf()))
                    &&(state.quote()==null||!state.quote().receivedAt().isAfter(c.asOf())))retained.put(provider,state);
        });
        var base=new MarketFlowEngine.Inputs(c.asOf(),c.snapshotId(),c.inputs().trend(),c.inputs().derivatives(),retained,store.etfAt(c.asOf()));
        return new MarketFlowEngine.Inputs(base.asOf(),base.compositeSnapshotId(),base.trend(),base.derivatives(),base.quotes(),base.etf(),features.capture(base));
    }
    public Report report() { return new Report(engine.evaluate(capture()),store.history(),enabled?collectorStatus:"DISABLED",lastRecordedAt,tape.health(),store.alerts()); }
    public MarketFlowStore.Saved saved(String id) {return store.find(id).orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));}
    @Override public synchronized void start(){
        if(running||!enabled)return;
        running=true;worker=Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("market-flow-assessment").factory());
        worker.scheduleWithFixedDelay(this::record,40,60,TimeUnit.SECONDS);
    }
    void record(){
        if(!running)return;
        try {
            var now=clock.instant();var slot=now.truncatedTo(ChronoUnit.HOURS);
            boolean hourly=store.recorded(slot,"HOURLY_PREVIEW");
            boolean closed=store.recorded(slot,"CLOSED_4H");
            boolean closeWindow=slot.getEpochSecond()%14400==0&&Duration.between(slot,now).toSeconds()<=900;
            if(hourly&&(!closeWindow||closed)){collectorStatus="READY";return;}
            var input=capture();var result=engine.evaluate(input);
            features.recordSamples(input.flow(),input.asOf());
            if(!slot.equals(result.asOf().truncatedTo(ChronoUnit.HOURS))||!running)return;
            if(!hourly)store.save(input,result,"HOURLY_PREVIEW",slot);
            if(!closed&&closeWindow&&canRecordClose(slot,result))store.save(input,result,"CLOSED_4H",slot);
            lastRecordedAt=result.asOf();collectorStatus="READY";
        }catch(RuntimeException failed){collectorStatus="STORAGE_OR_INPUT_ERROR";org.slf4j.LoggerFactory.getLogger(getClass()).warn("Market flow assessment failed: category={}",failed.getClass().getSimpleName());}
    }
    static boolean canRecordClose(Instant slot,MarketFlowEngine.Assessment r){
        return slot.getEpochSecond()%14400==0 && !r.asOf().isBefore(slot) && !r.asOf().isAfter(slot.plusSeconds(900))
                && (!r.version().equals(FlowRules.VERSION)||r.evidence().stream().anyMatch(e->e.id().equals("PRICE_CHANGE_4H")&&slot.equals(e.windowEnd())&&e.usable()))
                && r.candleThrough()!=null && !r.candleThrough().isBefore(slot.minusMillis(1)) && !r.candleThrough().isAfter(slot);
    }
    @Override public synchronized void stop(){running=false;if(worker!=null)worker.shutdownNow();}
    @Override public boolean isRunning(){return running;}
}
