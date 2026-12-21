package com.bitcoinwatch.market.candle;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false"})
@AutoConfigureMockMvc
class CandleApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private CandleIngestionService ingestionService;

    @Autowired
    private MarketCandleRepository repository;

    @BeforeEach
    void seedCandle() {
        repository.deleteAll();
        Instant openTime = Instant.parse("2026-09-08T00:00:00Z");
        ingestionService.upsert(new CandleData(
                MarketDataProviderId.BINANCE_SPOT, "BTCUSDT", CandleTimeframe.MINUTE_1,
                openTime, openTime.plusSeconds(60), BigDecimal.valueOf(100),
                BigDecimal.valueOf(110), BigDecimal.valueOf(90), BigDecimal.valueOf(105),
                BigDecimal.TEN, BigDecimal.valueOf(1000), true, CandleSource.REST,
                openTime.plusSeconds(60), openTime.plusSeconds(61)
        ));
    }

    @Test
    void candleApiRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/market/candles")
                        .param("provider", "BINANCE_SPOT")
                        .param("symbol", "BTCUSDT")
                        .param("timeframe", "1m"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void recoveryStatusRequiresAuthenticationAndExposesDurableCoverage() throws Exception {
        mockMvc.perform(get("/api/v1/market/candles/recovery")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/market/candles/recovery").with(user("viewer").roles("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.states").isArray())
                .andExpect(jsonPath("$.gaps").isArray()).andExpect(jsonPath("$.generatedAt").exists())
                .andExpect(jsonPath("$.enabled").value(false)).andExpect(jsonPath("$.running").value(false))
                .andExpect(jsonPath("$.storageUnavailable").value(false)).andExpect(jsonPath("$.configuredSeries.length()").value(16))
                .andExpect(jsonPath("$.tickerStaleAfterMillis").value(15000));
    }

    @Test
    void returnsStoredCandlesAndHonestUnavailableIndicators() throws Exception {
        mockMvc.perform(get("/api/v1/market/candles")
                        .with(user("viewer").roles("USER"))
                        .param("provider", "BINANCE_SPOT")
                        .param("symbol", "btcusdt")
                        .param("timeframe", "1m"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candles.length()").value(1))
                .andExpect(jsonPath("$.candles[0].close").value(105))
                .andExpect(jsonPath("$.gaps.length()").value(0));

        mockMvc.perform(get("/api/v1/market/indicators")
                        .with(user("viewer").roles("USER"))
                        .param("provider", "BINANCE_SPOT")
                        .param("symbol", "BTCUSDT")
                        .param("timeframe", "1m"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candleCount").value(1))
                .andExpect(jsonPath("$.indicators.ma20").doesNotExist())
                .andExpect(jsonPath("$.indicators.volume").value(10));
    }

    @Test
    void marketStructureApiRequiresAuthenticationAndReturnsHonestSparseResult() throws Exception {
        mockMvc.perform(get("/api/v1/market/structure")
                        .param("provider", "BINANCE_SPOT")
                        .param("symbol", "BTCUSDT")
                        .param("timeframe", "1m"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/market/structure")
                        .with(user("viewer").roles("USER"))
                        .param("provider", "BINANCE_SPOT")
                        .param("symbol", "BTCUSDT")
                        .param("timeframe", "1m"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.zones.supports.length()").value(0))
                .andExpect(jsonPath("$.zones.resistances.length()").value(0))
                .andExpect(jsonPath("$.trendState.state").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.trendState.score").doesNotExist())
                .andExpect(jsonPath("$.trendState.candlePolicy").value("CLOSED_ONLY"))
                .andExpect(jsonPath("$.trendState.ruleVersion").value("trend-v2.1"))
                .andExpect(jsonPath("$.trendState.timeframes.length()").value(3))
                .andExpect(jsonPath("$.trendState.timeframes[0].movement.status").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.trendState.timeframes[0].movement.closeChangePercent").doesNotExist())
                .andExpect(jsonPath("$.trendState.timeframes[0].movement.ma120SlopeAtrPerBar").doesNotExist())
                .andExpect(jsonPath("$.regime.regime").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.regime.score").doesNotExist());
    }
}
