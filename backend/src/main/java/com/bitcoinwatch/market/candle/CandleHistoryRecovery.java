package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

/** Bounded, restartable historical scans; independent of the live/recent collectors. */
@Component
class CandleHistoryRecovery implements SmartLifecycle {
    static final int PAGE_BARS=200;
    private static final Logger log=LoggerFactory.getLogger(CandleHistoryRecovery.class);
    private final CandleRecoveryStore store;
    private final CandleIngestionService ingestion;
    private final BinanceCandleRestClient binance;
    private final UpbitCandleRestClient upbit;
    private final CandleDataProperties properties;
    private final MarketDataProperties market;
    private final Clock clock;
    private final boolean enabled;
    private final Supplier<ScheduledExecutorService> schedulerFactory;
    private final Object cycleLock=new Object();
    private ScheduledExecutorService scheduler;
    private volatile boolean running;
    private volatile long generation;

    @Autowired
    CandleHistoryRecovery(CandleRecoveryStore store, CandleIngestionService ingestion, BinanceCandleRestClient binance,
            UpbitCandleRestClient upbit, CandleDataProperties properties, MarketDataProperties market, Clock marketDataClock,
            @Value("${app.candle-data.history-recovery-enabled:true}") boolean enabled) {
        this(store,ingestion,binance,upbit,properties,market,marketDataClock,enabled,
                () -> Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("candle-history-recovery").factory()));
    }
    CandleHistoryRecovery(CandleRecoveryStore store, CandleIngestionService ingestion, BinanceCandleRestClient binance,
            UpbitCandleRestClient upbit, CandleDataProperties properties, MarketDataProperties market, Clock clock,
            boolean enabled, Supplier<ScheduledExecutorService> schedulerFactory) {
        this.store=store; this.ingestion=ingestion; this.binance=binance; this.upbit=upbit;
        this.properties=properties; this.market=market; this.clock=clock;
        this.enabled=enabled && market.enabled() && properties.enabled(); this.schedulerFactory=schedulerFactory;
    }
    @Override public synchronized void start() {
        if(!enabled || running) return;
        running=true; generation++;
        scheduler=schedulerFactory.get();
        scheduler.scheduleWithFixedDelay(this::reconcile,5,5,TimeUnit.SECONDS);
    }
    void reconcile() {
        synchronized(cycleLock) {
            long epoch=generation;
            for(var timeframe:properties.timeframes().stream().distinct().toList()) {
                for(var provider:List.of(MarketDataProviderId.BINANCE_SPOT,MarketDataProviderId.UPBIT)) {
                    if(!active(epoch) || Thread.currentThread().isInterrupted()) return;
                    var key=new CandleRecoveryStore.Key(provider,
                            provider==MarketDataProviderId.UPBIT?market.upbit().symbol():market.binance().symbol(),timeframe);
                    try { recover(key,epoch); }
                    catch(RuntimeException failure) {
                        // Includes database outages: do not let a scheduler exception cancel all future runs.
                        log.warn("Candle recovery cycle unavailable: provider={}, timeframe={}, category={}",
                                provider,timeframe.code(),failure.getClass().getSimpleName());
                    }
                }
            }
        }
    }
    private void recover(CandleRecoveryStore.Key key,long epoch) {
        Instant now=clock.instant();
        Instant target=key.timeframe().floorOpenTime(now.minusSeconds(3));
        var state=store.initialize(key,target,properties.backfillLimit(),now);
        if(now.isBefore(state.nextAttempt())) return;
        var gap=store.dueGap(key,now);
        Instant from=gap==null?state.cursor():gap.from();
        if(gap==null && !from.isBefore(target)) { store.idle(state,target,now); return; }
        Instant to=gap==null?windowEnd(key.timeframe(),from,target):gap.to();
        int count=(int)key.timeframe().intervalsBetween(from,to);
        try {
            var page=key.provider()==MarketDataProviderId.UPBIT
                    ? upbit.fetch(key.symbol(),key.timeframe(),count,to)
                    : binance.fetch(key.symbol(),key.timeframe(),count,from,to);
            validate(key,page,from,to,count);
            if(!active(epoch) || Thread.currentThread().isInterrupted()) return;
            // Upbit has no startTime: an older row can be returned when there was no trade in the requested window.
            for(var candle:page) {
                if(!active(epoch) || Thread.currentThread().isInterrupted()) return;
                if(!candle.openTime().isBefore(from)) ingestion.upsert(candle);
            }
            if(!active(epoch) || Thread.currentThread().isInterrupted()) return;
            store.saved(state,from,to,target,gap,clock.instant());
            log.info("Candle recovery page saved: provider={}, symbol={}, timeframe={}, from={}, to={}, retry={}",
                    key.provider(),key.symbol(),key.timeframe().code(),from,to,gap!=null);
        } catch(InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch(IOException | RuntimeException failure) {
            if(!active(epoch)) return;
            Instant retryAt=clock.instant().plusSeconds(Math.min(3600,10L << Math.min(state.failures(),8)));
            if(failure instanceof UpbitCandleRestClient.RateLimitedException limited && limited.retryAt.isAfter(retryAt)) retryAt=limited.retryAt;
            if(failure instanceof BinanceCandleRestClient.RateLimitedException limited && limited.retryAt.isAfter(retryAt)) retryAt=limited.retryAt;
            // PostgreSQL/JDBC timestamps have a smaller range than Instant.MAX from an overflowing Retry-After.
            Instant max=Instant.parse("9999-12-31T00:00:00Z");
            if(retryAt.isAfter(max)) retryAt=max;
            store.failed(state,failure.getClass().getSimpleName(),retryAt,clock.instant());
            log.warn("Candle recovery pending: provider={}, timeframe={}, category={}, retryAt={}",
                    key.provider(),key.timeframe().code(),failure.getClass().getSimpleName(),retryAt);
        }
    }
    static Instant windowEnd(CandleTimeframe timeframe,Instant from,Instant target) {
        Instant to=from;
        for(int i=0;i<PAGE_BARS && to.isBefore(target);i++) to=timeframe.nextOpenTime(to);
        return to.isAfter(target)?target:to;
    }
    private void validate(CandleRecoveryStore.Key key,List<CandleData> page,Instant from,Instant to,int count) throws IOException {
        if(page.size()>count) throw new IOException("Recovery page exceeds requested count");
        var seen=new HashSet<Instant>();
        for(var c:page) {
            if(c.provider()!=key.provider() || !c.symbol().equals(key.symbol()) || c.timeframe()!=key.timeframe()
                    || c.source()!=CandleSource.REST || !c.closed() || !c.openTime().isBefore(to)
                    || (key.provider()!=MarketDataProviderId.UPBIT && c.openTime().isBefore(from))
                    || !c.openTime().equals(key.timeframe().floorOpenTime(c.openTime()))
                    || !c.closeTime().equals(key.timeframe().nextOpenTime(c.openTime())) || c.closeTime().isAfter(to)
                    || c.receivedAt().isAfter(clock.instant()) || c.eventTime().isAfter(c.receivedAt())
                    || c.eventTime().isBefore(c.openTime()) || !seen.add(c.openTime()))
                throw new IOException("Invalid historical candle page");
        }
    }
    private boolean active(long epoch) { return running && epoch==generation; }
    @Override public synchronized void stop() { running=false; generation++; if(scheduler!=null) scheduler.shutdownNow(); }
    @Override public boolean isRunning() { return running; }
    boolean isEnabled() { return enabled; }
    @Override public int getPhase() { return Integer.MAX_VALUE-210; }
}
