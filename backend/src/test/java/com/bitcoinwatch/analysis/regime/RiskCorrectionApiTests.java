package com.bitcoinwatch.analysis.regime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.bitcoinwatch.market.derivatives.*;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:risk-correction-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class RiskCorrectionApiTests {
    private static final Instant NOW = Instant.parse("2026-09-09T00:01:00Z");
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean DerivativesService derivatives;
    @MockitoBean(name = "marketDataClock") Clock clock;

    @BeforeEach void time() { when(clock.instant()).thenReturn(NOW); }

    @Test void realEngineWarningSurvivesSerializationAndCompositeApi() throws Exception {
        useSnapshot(true);
        mvc.perform(get("/api/v1/market/derivatives").with(user("viewer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.providers[0].priceOiState").value("BUILDUP_UP"))
                .andExpect(jsonPath("$.providers[0].fundingQuality").value("READY"))
                .andExpect(jsonPath("$.providers[0].riskSignals[0].code").value("NEGATIVE_FUNDING_EXTREME"))
                .andExpect(jsonPath("$.providers[0].riskSignals[0].severity").value("CAUTION"));
        mvc.perform(get("/api/v1/market/regime").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.risk").value("CAUTION"))
                .andExpect(jsonPath("$.areas[1].reasons[2].id").value("DERIVATIVES:BINANCE_FUTURES:NEGATIVE_FUNDING_EXTREME"))
                .andExpect(jsonPath("$.inputs.derivatives.providers[0].priceOiState").value("BUILDUP_UP"));
    }

    @Test void missingMetadataKeepsOiButCannotSerializeAFalseNormalRisk() throws Exception {
        useSnapshot(false);
        mvc.perform(get("/api/v1/market/derivatives").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.providers[0].status").value("PARTIAL"))
                .andExpect(jsonPath("$.providers[0].priceOiQuality").value("READY"))
                .andExpect(jsonPath("$.providers[0].metrics.fundingRatePercent").value(-0.05))
                .andExpect(jsonPath("$.providers[0].metrics.fundingRate8hPercent").doesNotExist())
                .andExpect(jsonPath("$.providers[0].riskSignals.length()").value(0));
        mvc.perform(get("/api/v1/market/regime").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.risk").value("PARTIAL_UNKNOWN"))
                .andExpect(jsonPath("$.areas[1].coveragePercent").value(25));
        mvc.perform(get("/api/v1/market/derivatives")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/regime")).andExpect(status().isUnauthorized());
    }

    @Test void legacyStoredProviderCanBeReadWithoutInventingNewQualityOrSignals() {
        var old = json.readValue("""
                {"provider":"BINANCE_FUTURES","symbol":"BTCUSDT","status":"READY","state":"LONG_CROWDING",
                 "receivedAt":"2026-09-08T00:00:00Z","lastAttemptAt":"2026-09-08T00:00:00Z",
                 "source":"https://example.test","openInterestBasis":"SINGLE_SIDE","metrics":null,
                 "evidence":[],"warnings":[]}
                """, DerivativesContext.ProviderContext.class);
        assertThat(old.state()).isEqualTo("LONG_CROWDING");
        assertThat(old.fundingQuality()).isEqualTo("LEGACY_UNVERIFIED");
        assertThat(old.priceOiQuality()).isEqualTo("LEGACY_UNVERIFIED");
        assertThat(old.riskSignals()).isEmpty();
    }

    private void useSnapshot(boolean metadata) {
        Instant end = NOW.minusSeconds(60);
        var snapshot = new DerivativesSnapshot("BINANCE_FUTURES", NOW, "https://example.test",
                List.of(new Point(end.minusSeconds(8*3600), new BigDecimal("-0.0003")), new Point(end, new BigDecimal("-0.0005"))),
                List.of(new Point(end.minusSeconds(3600), new BigDecimal("100")), new Point(end, new BigDecimal("102"))),
                List.of(new Point(end.minusSeconds(3600), new BigDecimal("100")), new Point(end, new BigDecimal("100.8"))), "SINGLE_SIDE",
                metadata ? List.of(new FundingSchedule("BINANCE_FUTURES", "BTCUSDT", 480, "https://example.test/explicit-fixture",
                        NOW,NOW,end.minusSeconds(24*3600),end)) : List.of(), metadata ? "READY" : "UNAVAILABLE");
        var context = new DerivativesEngine().analyze(Map.of("BINANCE_FUTURES", new DerivativesEngine.Observation(true,snapshot,NOW,null)), NOW, Duration.ofMinutes(3));
        when(derivatives.context()).thenReturn(context);
        when(derivatives.contextAt(any())).thenReturn(context);
    }
}
