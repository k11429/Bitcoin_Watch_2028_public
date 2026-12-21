package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "app.environment.enabled=false", "app.derivatives.enabled=false", "app.history-recovery.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:candle-persistence-tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE"})
class CandlePersistenceTests {

    @Autowired
    private CandleIngestionService ingestionService;

    @Autowired
    private CandleQueryService queryService;

    @Autowired
    private CandleGapDetector gapDetector;

    @Autowired
    private MarketCandleRepository repository;

    @BeforeEach
    void clearCandles() {
        repository.deleteAll();
    }

    @Test
    void duplicateIdentityUpdatesLatestValuesWithoutCreatingAnotherRow() {
        Instant openTime = Instant.parse("2026-09-08T00:00:00Z");
        ingestionService.upsert(candle(openTime, "100", "101", false, CandleSource.WEBSOCKET));
        ingestionService.upsert(candle(openTime, "100", "105", true, CandleSource.REST));

        assertThat(repository.count()).isEqualTo(1);
        MarketCandle stored = repository.findAll().getFirst();
        assertThat(stored.getClosePrice()).isEqualByComparingTo("105");
        assertThat(stored.isClosed()).isTrue();
        assertThat(stored.getSource()).isEqualTo(CandleSource.REST);
    }

    @Test
    void returnsAscendingCandlesAndReportsMissingIntervals() {
        Instant first = Instant.parse("2026-09-08T00:00:00Z");
        ingestionService.upsert(candle(first, "100", "101", true, CandleSource.REST));
        ingestionService.upsert(candle(first.plusSeconds(180), "103", "104", true, CandleSource.REST));

        List<MarketCandle> candles = queryService.latest(
                MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", CandleTimeframe.MINUTE_1, 10);
        List<CandleGap> gaps = gapDetector.detect(candles, CandleTimeframe.MINUTE_1);

        assertThat(candles).extracting(MarketCandle::getOpenTime).containsExactly(
                first, first.plusSeconds(180));
        assertThat(gaps).containsExactly(new CandleGap(
                first.plusSeconds(60), first.plusSeconds(120), 2));
    }

    @Test void restConfirmsTheSameLastTradeAndLateStreamCannotReplaceIt() {
        var open = Instant.parse("2026-09-09T08:00:00Z");
        ingestionService.upsert(upbit(open, "101", false, CandleSource.WEBSOCKET, 50, 51));
        ingestionService.upsert(upbit(open, "105", true, CandleSource.REST, 50, 65));
        ingestionService.upsert(upbit(open, "102", false, CandleSource.WEBSOCKET, 50, 66));
        ingestionService.upsert(upbit(open, "103", false, CandleSource.WEBSOCKET, 55, 67));
        var saved = repository.findAll().getFirst();
        assertThat(repository.count()).isEqualTo(1);
        assertThat(saved.isClosed()).isTrue();
        assertThat(saved.getClosePrice()).isEqualByComparingTo("105");
        assertThat(saved.getSource()).isEqualTo(CandleSource.REST);
        assertThat(saved.getReceivedAt()).isEqualTo(open.plusSeconds(65));
    }

    @Test void staleRestEventCannotOverwriteNewerStreamAndRemainsUnverified() {
        var open = Instant.parse("2026-09-09T08:00:00Z");
        ingestionService.upsert(upbit(open, "105", false, CandleSource.WEBSOCKET, 55, 56));
        ingestionService.upsert(upbit(open, "101", true, CandleSource.REST, 50, 65));
        var saved = repository.findAll().getFirst();
        assertThat(saved.isClosed()).isFalse();
        assertThat(saved.getClosePrice()).isEqualByComparingTo("105");
    }

    @Test void newerRestCorrectionIsAllowedButOlderEqualEventResponseIsNot() {
        var open = Instant.parse("2026-09-09T08:00:00Z");
        ingestionService.upsert(upbit(open, "105", true, CandleSource.REST, 55, 65));
        ingestionService.upsert(upbit(open, "107", true, CandleSource.REST, 55, 67));
        ingestionService.upsert(upbit(open, "106", true, CandleSource.REST, 55, 66));
        ingestionService.upsert(upbit(open, "108", false, CandleSource.REST, 56, 68));
        var saved = repository.findAll().getFirst();
        assertThat(saved.isClosed()).isTrue();
        assertThat(saved.getClosePrice()).isEqualByComparingTo("107");
        assertThat(saved.getReceivedAt()).isEqualTo(open.plusSeconds(67));
    }

    @Test void pendingQueryOnlyReturnsBoundedExpiredUnverifiedUpbitRows() {
        var open = Instant.parse("2026-09-09T08:00:00Z");
        ingestionService.upsert(upbit(open, "101", false, CandleSource.WEBSOCKET, 50, 51));
        ingestionService.upsert(upbit(open.plusSeconds(60), "102", true, CandleSource.REST, 50, 65));
        ingestionService.upsert(upbit(open.plusSeconds(120), "103", true, CandleSource.WEBSOCKET, 50, 61));
        ingestionService.upsert(upbit(open.plusSeconds(180), "104", false, CandleSource.WEBSOCKET, 50, 51));
        ingestionService.upsert(candle(open, "100", "105", true, CandleSource.REST));
        var pending = repository.findPendingCloseVerification(MarketDataProviderId.UPBIT, "KRW-BTC", CandleTimeframe.MINUTE_1,
                open, open.plusSeconds(180), CandleSource.WEBSOCKET, PageRequest.of(0, 200));
        assertThat(pending).extracting(MarketCandle::getOpenTime).containsExactly(open.plusSeconds(120), open);
        assertThat(repository.findPendingCloseVerification(MarketDataProviderId.UPBIT, "KRW-BTC", CandleTimeframe.MINUTE_1,
                open, open.plusSeconds(59), CandleSource.WEBSOCKET, PageRequest.of(0, 200))).isEmpty();
    }

    @Test void simultaneousFirstInsertAndUpdatesCommitWithoutDuplicatesOrRegression() throws Exception {
        var open = Instant.parse("2026-09-09T08:00:00Z");
        var begin = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(4)) {
            var results = IntStream.range(0, 16).mapToObj(i -> pool.submit(() -> {
                begin.await();
                return ingestionService.upsert(upbit(open, Integer.toString(100 + i), true, CandleSource.REST, 40 + i, 65 + i));
            })).toList();
            begin.countDown();
            for (var result : results) result.get(10, TimeUnit.SECONDS);
        }
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findAll().getFirst().getClosePrice()).isEqualByComparingTo("115");
    }

    private static CandleData upbit(Instant open, String close, boolean closed, CandleSource source, int event, int received) {
        return new CandleData(MarketDataProviderId.UPBIT, "KRW-BTC", CandleTimeframe.MINUTE_1, open, open.plusSeconds(60),
                BigDecimal.valueOf(100), BigDecimal.valueOf(120), BigDecimal.valueOf(90), new BigDecimal(close),
                BigDecimal.TEN, BigDecimal.valueOf(1000), closed, source, open.plusSeconds(event), open.plusSeconds(received));
    }

    private static CandleData candle(
            Instant openTime, String open, String close, boolean closed, CandleSource source
    ) {
        BigDecimal openPrice = new BigDecimal(open);
        BigDecimal closePrice = new BigDecimal(close);
        return new CandleData(
                MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", CandleTimeframe.MINUTE_1,
                openTime, openTime.plusSeconds(60), openPrice,
                openPrice.max(closePrice).add(BigDecimal.ONE),
                openPrice.min(closePrice).subtract(BigDecimal.ONE), closePrice,
                BigDecimal.TEN, BigDecimal.valueOf(1000), closed, source,
                openTime.plusSeconds(closed ? 60 : 30), openTime.plusSeconds(61)
        );
    }
}
