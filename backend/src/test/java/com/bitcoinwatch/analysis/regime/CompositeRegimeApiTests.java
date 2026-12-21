package com.bitcoinwatch.analysis.regime;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false"})
@AutoConfigureMockMvc
class CompositeRegimeApiTests {
    @Autowired MockMvc mvc;
    @Test void endpointsRequireLogin() throws Exception {
        mvc.perform(get("/api/v1/market/regime")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/environment/extensions")).andExpect(status().isUnauthorized());
    }
    @Test void missingDataIsNotNeutralAndInputSourcesAreRetained() throws Exception {
        mvc.perform(get("/api/v1/market/regime").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ruleVersion").value("composite-regime-v1.2"))
                .andExpect(jsonPath("$.quality").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.direction").value("INSUFFICIENT_DATA")).andExpect(jsonPath("$.risk").value("UNKNOWN"))
                .andExpect(jsonPath("$.areas.length()").value(5)).andExpect(jsonPath("$.inputs.historicalReplayEligible").value(false))
                .andExpect(jsonPath("$.inputs.environment.domains.length()").value(3));
    }
    @Test void extensionSkeletonsCannotPretendToBeLiveObservations() throws Exception {
        mvc.perform(get("/api/v1/market/environment/extensions").with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.extensions.length()").value(3))
                .andExpect(jsonPath("$.extensions[0].status").value("NOT_INTEGRATED"))
                .andExpect(jsonPath("$.extensions[0].includedInRegime").value(false))
                .andExpect(jsonPath("$.extensions[1].includedInRegime").value(false))
                .andExpect(jsonPath("$.extensions[2].includedInRegime").value(false));
    }
}
