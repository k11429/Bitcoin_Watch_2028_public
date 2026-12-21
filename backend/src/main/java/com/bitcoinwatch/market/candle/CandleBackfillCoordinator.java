package com.bitcoinwatch.market.candle;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.MarketDataProviderId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

@Component
final class CandleBackfillCoordinator implements SmartLifecycle {

    private static final Logger logger = LoggerFactory.getLogger(CandleBackfillCoordinator.class);

    private final ScheduledExecutorService scheduler;
    private final MarketDataProperties marketProperties;
    private final CandleDataProperties properties;
    private final BinanceCandleRestClient binanceClient;
    private final CandleIngestionService ingestionService;
    private final UpbitCandleRestClient upbitClient;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile ScheduledFuture<?> reconciliationTask;

    CandleBackfillCoordinator(
            ScheduledExecutorService marketDataScheduler,
            MarketDataProperties marketProperties,
            CandleDataProperties properties,
            BinanceCandleRestClient binanceClient,
            CandleIngestionService ingestionService,
            UpbitCandleRestClient upbitClient
    ) {
        this.scheduler = marketDataScheduler;
        this.marketProperties = marketProperties;
        this.properties = properties;
        this.binanceClient = binanceClient;
        this.ingestionService = ingestionService;
        this.upbitClient = upbitClient;
    }

    @Override
    public void start() {
        if (!marketProperties.enabled() || !properties.enabled() || !running.compareAndSet(false, true)) {
            return;
        }
        long intervalMillis = properties.reconciliationInterval().toMillis();
        reconciliationTask = scheduler.scheduleWithFixedDelay(
                this::backfillSafely, 0, intervalMillis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void stop() {
        running.set(false);
        if (reconciliationTask != null) {
            reconciliationTask.cancel(false);
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    @Override
    public int getPhase() {
        return Integer.MAX_VALUE - 200;
    }

    private void backfillSafely() {
        if (!running.get()) {
            return;
        }
        for (CandleTimeframe timeframe : properties.timeframes()) {
            backfillOne(MarketDataProviderId.BINANCE_SPOT, marketProperties.binance().symbol(), timeframe);
            backfillOne(MarketDataProviderId.UPBIT, marketProperties.upbit().symbol(), timeframe);
        }
    }

    private void backfillOne(MarketDataProviderId provider, String symbol, CandleTimeframe timeframe) {
        try {
            List<CandleData> candles = provider == MarketDataProviderId.BINANCE_SPOT
                    ? binanceClient.fetch(symbol, timeframe, properties.backfillLimit(), null, null)
                    : fetchUpbitCandles(symbol, timeframe);
            ingestionService.upsertAll(candles);
            logger.info("Candle backfill completed: provider={}, symbol={}, timeframe={}, count={}",
                    provider, symbol, timeframe.code(), candles.size());
        } catch (RuntimeException | IOException | InterruptedException error) {
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            logger.warn("Candle backfill failed: provider={}, symbol={}, timeframe={}, error={}",
                    provider, symbol, timeframe.code(), rootMessage(error));
        }
    }

    // Upbit caps each page at 200. Keep at least 200 completed bars plus the current bar.
    List<CandleData> fetchUpbitCandles(String symbol, CandleTimeframe timeframe) throws IOException, InterruptedException {
        int target = Math.max(201, properties.backfillLimit());
        TreeMap<Instant, CandleData> collected = new TreeMap<>();
        Instant cursor = null;
        while (collected.size() < target) {
            int count = Math.min(200, target - collected.size());
            List<CandleData> page;
            try {
                page = upbitClient.fetch(symbol, timeframe, count, cursor);
            } catch (IOException failure) {
                if (collected.isEmpty()) throw failure;
                logger.warn("Upbit older candle page unavailable: symbol={}, timeframe={}, retained={}",
                        symbol, timeframe.code(), collected.size());
                break;
            }
            int before = collected.size();
            for (CandleData candle : page) {
                if (cursor == null || candle.openTime().isBefore(cursor)) collected.put(candle.openTime(), candle);
            }
            if (collected.size() == before || page.size() < count) break;
            cursor = collected.firstKey();
            if (collected.size() < target) Thread.sleep(120); // Stay below the shared candle request limit.
        }
        return List.copyOf(collected.values());
    }

    private static String rootMessage(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName() + ": " + String.valueOf(root.getMessage());
    }
}
