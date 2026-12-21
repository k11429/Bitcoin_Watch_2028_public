package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.TechnicalIndicatorEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEngine;
import com.bitcoinwatch.analysis.structure.SupportResistanceEventEngine;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:zone-event-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class MarketStructureEventTests {
    private static final Instant START = Instant.parse("2026-09-01T00:00:00Z");
    private static final Instant NOW = START.plusSeconds(12 * 3600);
    @Autowired MarketStructureEventStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired SupportResistanceEventEngine engine;
    @Autowired MockMvc mvc;
    @MockitoBean CandleQueryService query;
    @MockitoBean(name = "marketDataClock") Clock clock;

    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(NOW);
        jdbc.update("DELETE FROM market_zone_event");
        jdbc.update("UPDATE market_zone_event_scope SET input_fingerprint=NULL,evaluated_at=NULL,closed_through=NULL,received_through=NULL");
        when(query.latest(any(), anyString(), any(), anyInt())).thenAnswer(i ->
                i.getArgument(2) == CandleTimeframe.HOUR_1 ? candles() : List.of());
    }

    @Test void persistedEventReopensWithSameIdentityBoundaryAndFirstDetection() {
        var input = eventCandles();
        var first = store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, input, NOW);
        var reopened = new MarketStructureEventStore(jdbc, json,
                new SupportResistanceEventEngine(new SupportResistanceEngine(), new TechnicalIndicatorEngine()));
        var second = reopened.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, input, NOW.plusSeconds(60));
        assertThat(second).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event", Integer.class)).isEqualTo(1);
        assertThat(first.getFirst().lower()).isEqualByComparingTo("95.65");
        assertThat(first.getFirst().firstDetectedAt()).isEqualTo(NOW);
    }

    @Test void simultaneousPollingDoesNotDuplicateTheLedger() throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, eventCandles(), NOW));
            var b = pool.submit(() -> store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, eventCandles(), NOW));
            assertThat(a.get()).isEqualTo(b.get());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event", Integer.class)).isEqualTo(1);
    }

    @Test void anOlderRequestArrivingAfterNewConfirmationCannotRewindLedgerOrFingerprint() {
        var full = eventCandles();
        var newer = store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, full, NOW.plusSeconds(120));
        String fingerprint = jdbc.queryForObject("SELECT input_fingerprint FROM market_zone_event_scope WHERE scope_key='BINANCE_SPOT/BTCUSDT/1h'", String.class);
        var delayed = store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, full.subList(0, 6), NOW);
        assertThat(delayed).isEqualTo(newer);
        assertThat(delayed.getFirst().state()).isEqualTo("CONFIRMED");
        assertThat(delayed.getFirst().quality()).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT input_fingerprint FROM market_zone_event_scope WHERE scope_key='BINANCE_SPOT/BTCUSDT/1h'", String.class)).isEqualTo(fingerprint);
        // Even a later request timestamp cannot replace a newer closed-candle watermark with fewer candles.
        assertThat(store.evaluate("BINANCE_SPOT", "BTCUSDT", CandleTimeframe.HOUR_1, full.subList(0, 6), NOW.plusSeconds(180))).isEqualTo(newer);
    }

    @Test void aGapBeforeTheFirstPossibleCrossingIsPartialRatherThanAnEmptyNormalLedger() {
        var empty = mock(MarketStructureEventStore.class);
        when(empty.evaluate(anyString(), anyString(), any(), any(), any())).thenReturn(List.of());
        var input = new ArrayList<>(candles()); input.remove(5);
        var candidate = new com.bitcoinwatch.analysis.structure.SupportResistanceResult(null, null, List.of(), List.of());
        var result = new MarketStructureEventService(empty).attach(candidate, MarketDataProviderId.BINANCE_SPOT,
                "BTCUSDT", CandleTimeframe.HOUR_1, input, NOW);
        assertThat(result.eventQuality()).isEqualTo("PARTIAL");
        assertThat(result.eventWarnings().getFirst()).contains("누락", "보류");
        assertThat(result.recentEvents()).isEmpty();
    }

    @Test void authenticatedApiSeparatesEmptyNearestSupportFromConfirmedCrossingAndIgnoresChartLimit() throws Exception {
        mvc.perform(get("/api/v1/market/structure?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=1h"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/structure?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=1h&limit=1").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.zones.supports.length()").value(0))
                .andExpect(jsonPath("$.zones.eventQuality").value("READY"))
                .andExpect(jsonPath("$.zones.recentEvents[0].state").value("CONFIRMED"))
                .andExpect(jsonPath("$.zones.recentEvents[0].lower").value(95.65))
                .andExpect(jsonPath("$.zones.recentEvents[0].historicalReconstruction").value(true));
        mvc.perform(get("/api/v1/market/structure?provider=BINANCE_SPOT&symbol=BTCUSDT&timeframe=1h&limit=250").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.zones.recentEvents.length()").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event", Integer.class)).isEqualTo(1);
        mvc.perform(get("/api/v1/market/structure?provider=BINANCE_SPOT&symbol=BTCUSDT&limit=1001").with(user("viewer")))
                .andExpect(status().isBadRequest());
    }

    @Test void unsupportedMarketDoesNotCreateAnArbitraryLedgerScope() throws Exception {
        mvc.perform(get("/api/v1/market/structure?provider=BINANCE_SPOT&symbol=ETHUSDT&timeframe=1h").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.zones.eventQuality").value("UNSUPPORTED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event_scope", Integer.class)).isEqualTo(16);
    }

    @Test void storageFailurePreservesCandidatesButNeverReturnsUncommittedEvents() {
        var failed = mock(MarketStructureEventStore.class);
        when(failed.evaluate(anyString(), anyString(), any(), any(), any())).thenThrow(new IllegalStateException("secret SQL"));
        var firstFive = candles().subList(0, 5);
        var bars = firstFive.stream().map(c -> new PriceBar(c.getOpenTime(), c.getOpenPrice(), c.getHighPrice(), c.getLowPrice(),
                c.getClosePrice(), c.getBaseVolume())).toList();
        var candidate = new SupportResistanceEngine().analyze(bars, new TechnicalIndicatorEngine().calculate(bars), t -> t.plusSeconds(3600));
        var result = new MarketStructureEventService(failed).attach(candidate, MarketDataProviderId.BINANCE_SPOT, "BTCUSDT",
                CandleTimeframe.HOUR_1, firstFive, NOW);
        assertThat(result.supports()).hasSize(1);
        assertThat(result.eventQuality()).isEqualTo("ERROR");
        assertThat(result.recentEvents()).isEmpty();
        assertThat(result.eventWarnings()).noneMatch(message -> message.contains("secret"));
    }

    private List<SupportResistanceEventEngine.Candle> eventCandles() {
        return candles().stream().map(c -> new SupportResistanceEventEngine.Candle(new PriceBar(c.getOpenTime(), c.getOpenPrice(),
                c.getHighPrice(), c.getLowPrice(), c.getClosePrice(), c.getBaseVolume()), c.getCloseTime(), true, c.getReceivedAt())).toList();
    }
    private List<MarketCandle> candles() {
        return new ArrayList<>(List.of(candle(0, 97, 97.5, 96.5), candle(1, 97, 97.5, 96.5),
                candle(2, 96.5, 97, 96), candle(3, 97, 97.5, 96.5), candle(4, 97, 97.5, 96.5),
                candle(5, 94, 94.5, 93.5), candle(6, 93, 93.5, 92.5)));
    }
    private MarketCandle candle(int index, double close, double high, double low) {
        Instant open = START.plusSeconds(index * 3600L), end = open.plusSeconds(3600);
        return MarketCandle.create(new CandleData(MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", CandleTimeframe.HOUR_1, open, end,
                BigDecimal.valueOf(close), BigDecimal.valueOf(high), BigDecimal.valueOf(low), BigDecimal.valueOf(close),
                BigDecimal.TEN, BigDecimal.TEN, true, CandleSource.REST, end, end), end);
    }
}
