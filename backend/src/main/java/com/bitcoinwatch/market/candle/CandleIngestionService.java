package com.bitcoinwatch.market.candle;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class CandleIngestionService {

    private final MarketCandleRepository repository;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public CandleIngestionService(MarketCandleRepository repository, Clock marketDataClock,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.clock = marketDataClock;
        transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public synchronized MarketCandle upsert(CandleData data) {
        // Keep the commit inside the same monitor as the lookup. A synchronized
        // @Transactional method releases its monitor before the proxy commits.
        return transaction.execute(status -> upsertInTransaction(data));
    }

    private MarketCandle upsertInTransaction(CandleData data) {
        Instant now = clock.instant();
        MarketCandle candle = repository.findByProviderAndSymbolAndTimeframeAndOpenTime(
                        data.provider(), data.symbol(), data.timeframe(), data.openTime())
                .orElseGet(() -> MarketCandle.create(data, now));

        if (candle.getId() != null) {
            if (data.eventTime().isBefore(candle.getEventTime())) {
                return candle;
            }
            if (data.provider() == MarketDataProviderId.UPBIT) {
                // REST-confirmed closed OHLCV must not be replaced by a delayed
                // pre-close stream update, including equal event timestamps.
                if (candle.isClosed() && candle.getSource() == CandleSource.REST
                        && (data.source() != CandleSource.REST || !data.closed())) return candle;
                if (data.eventTime().equals(candle.getEventTime())
                        && data.receivedAt().isBefore(candle.getReceivedAt())) return candle;
            }
            candle.apply(data, now);
        }
        return repository.save(candle);
    }

    public void upsertAll(List<CandleData> candles) {
        candles.forEach(this::upsert);
    }
}
