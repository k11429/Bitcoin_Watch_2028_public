package com.bitcoinwatch.market.environment;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false"})
@AutoConfigureMockMvc
class EnvironmentApiTests {
    @Autowired MockMvc mvc;
    @Test void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/market/environment")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/market/environment/refresh-market").with(csrf())).andExpect(status().isUnauthorized());
    }
    @Test void disabledProvidersAreExplicit() throws Exception {
        mvc.perform(get("/api/v1/market/environment").with(user("viewer").roles("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ruleVersion").value("environment-v1.0"))
                .andExpect(jsonPath("$.coveragePercent").value(0)).andExpect(jsonPath("$.domains.length()").value(3))
                .andExpect(jsonPath("$.domains[0].metrics[0].status").value("DISABLED"))
                .andExpect(jsonPath("$.domains[1].label").value("BTC·ETH 도미넌스"))
                .andExpect(jsonPath("$.domains[1].metrics[0].id").value("BTC_DOMINANCE"))
                .andExpect(jsonPath("$.domains[1].metrics[0].label").value("BTC 도미넌스"))
                .andExpect(jsonPath("$.domains[1].metrics[1].label").value("ETH 도미넌스"))
                .andExpect(jsonPath("$.domains[1].metrics[2].label").value("전체 시가총액"));
    }
    @Test void refreshRequiresCsrfAndCannotStartDisabledCollector() throws Exception {
        mvc.perform(post("/api/v1/market/environment/refresh-market").with(user("viewer"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/market/environment/refresh-market").with(user("viewer")).with(csrf())).andExpect(status().isTooManyRequests());
    }
}
