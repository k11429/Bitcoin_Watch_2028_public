package com.bitcoinwatch.market.derivatives;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false"})
@AutoConfigureMockMvc
class DerivativesApiTests {
    @Autowired MockMvc mvc;
    @Test void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/market/derivatives")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/derivatives/funding-history")).andExpect(status().isUnauthorized());
    }
    @Test void disabledProvidersAreExplicitWithoutInventedMetrics() throws Exception {
        mvc.perform(get("/api/v1/market/derivatives").with(user("viewer").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ruleVersion").value("derivatives-v1.1"))
                .andExpect(jsonPath("$.state").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.coveragePercent").value(0))
                .andExpect(jsonPath("$.providers.length()").value(2))
                .andExpect(jsonPath("$.providers[0].status").value("DISABLED"))
                .andExpect(jsonPath("$.providers[0].metrics").doesNotExist());
        mvc.perform(get("/api/v1/market/derivatives/funding-history").with(user("viewer").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].state").value("DISABLED"))
                .andExpect(jsonPath("$[0].fundingQuality").value("DISABLED"))
                .andExpect(jsonPath("$[0].availableSettlements").value(0));
    }
}
