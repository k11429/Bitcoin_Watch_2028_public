package com.bitcoinwatch.system;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.beans.factory.annotation.Autowired;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "app.environment.enabled=false", "app.derivatives.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:runtime-history-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class RuntimeHistoryApiTests {
    @Autowired MockMvc mvc;
    @MockitoSpyBean RuntimeHistoryService service;

    @Test void historyRequiresLoginAndReturnsCurrentRuntimeEvidence() throws Exception {
        mvc.perform(get("/api/v1/system/runtime-history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/system/runtime-history").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("runtime-history-v1"))
                .andExpect(jsonPath("$.windowHours").value(24))
                .andExpect(jsonPath("$.heartbeatSeconds").value(60))
                .andExpect(jsonPath("$.sessions[0].current").value(true))
                .andExpect(jsonPath("$.sessions[0].state").value("READY"));
    }

    @Test void onlyOneBoundedWindowParameterIsAccepted() throws Exception {
        mvc.perform(get("/api/v1/system/runtime-history?hours=168").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.windowHours").value(168));
        mvc.perform(get("/api/v1/system/runtime-history?hours=72").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/system/runtime-history?hours=24&hours=168").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/system/runtime-history?hours=24&source=x").with(user("viewer"))).andExpect(status().isBadRequest());
    }

    @Test void storageFailureDoesNotExposeInternalCause() throws Exception {
        doThrow(new org.springframework.dao.DataRetrievalFailureException("private-database-detail")).when(service).report(24);
        mvc.perform(get("/api/v1/system/runtime-history").with(user("viewer"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("RUNTIME_HISTORY_UNAVAILABLE"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private-database-detail"))));
    }
}
