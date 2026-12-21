package com.bitcoinwatch.market;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.market-data.enabled=false")
@AutoConfigureMockMvc
class MarketDataApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/market/overview"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void browserStreamStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/ws/v1/market")
                        .header("Origin", "http://127.0.0.1:5173"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void reportsBothDisabledProvidersWhenCollectionIsDisabledForTests() throws Exception {
        mockMvc.perform(get("/api/v1/market/overview").with(user("viewer").roles("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tickers.length()").value(0))
                .andExpect(jsonPath("$.providers.length()").value(2))
                .andExpect(jsonPath("$.providers[0].state").value("DISABLED"))
                .andExpect(jsonPath("$.providers[1].state").value("DISABLED"));
    }
}
