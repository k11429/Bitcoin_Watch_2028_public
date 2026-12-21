package com.bitcoinwatch.assistant;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "app.derivatives.enabled=false", "app.environment.enabled=false", "app.history-recovery.enabled=false",
        "app.assistant.enabled=false", "spring.datasource.url=jdbc:h2:mem:assistant-api;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AssistantApiTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    AppUserPrincipal principal(long id) {
        var user = UserAccount.create("assistant-" + id, null, "Assistant", "fixture", UserRole.USER, false, Instant.now());
        ReflectionTestUtils.setField(user, "id", id); return AppUserPrincipal.from(user);
    }

    @Test void actualIndicatorResponseCarriesFrozenAccountBoundContext() throws Exception {
        var source = mvc.perform(get("/api/v1/market/indicators").with(user(principal(41)))
                        .param("provider", "BINANCE_SPOT").param("symbol", "BTCUSDT").param("timeframe", "1h").param("limit", "250"))
                .andExpect(status().isOk()).andExpect(header().exists(ExplanationSnapshotAdvice.HEADER))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        String id = source.getResponse().getHeader(ExplanationSnapshotAdvice.HEADER);
        mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(41))).header("X-Assistant-Account", "41"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(41))
                .andExpect(jsonPath("$.configured").value(false)).andExpect(jsonPath("$.context.kind").value("INDICATORS"))
                .andExpect(jsonPath("$.context.market").value("BINANCE_SPOT:BTCUSDT"));
        mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(42))).header("X-Assistant-Account", "42"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTEXT_UNAVAILABLE"));
        mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(42))).header("X-Assistant-Account", "41"))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("ACCOUNT_CHANGED"));
    }

    @Test void endpointRequiresLoginAccountAssertionAndCsrf() throws Exception {
        mvc.perform(get("/api/me/assistant/contexts/not-found")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me/assistant/contexts/not-found").with(user(principal(41))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("ACCOUNT_REQUIRED"));
        mvc.perform(post("/api/me/assistant/contexts/not-found/messages").with(user(principal(41)))
                        .header("X-Assistant-Account", "41").contentType("application/json")
                        .content("{\"requestId\":\"d26b274a-b410-49bb-bf11-02b2a3a89ad4\",\"question\":\"설명\",\"consent\":true}"))
                .andExpect(status().isForbidden());
    }

    @Test void actualTimingResponseCarriesAllThreeFrozenRulesWithOwnerIsolation() throws Exception {
        var source = mvc.perform(get("/api/v1/market/timing").with(user(principal(51)))
                        .param("provider", "UPBIT").param("symbol", "KRW-BTC"))
                .andExpect(status().isOk()).andExpect(header().exists(ExplanationSnapshotAdvice.HEADER))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn();
        String id = source.getResponse().getHeader(ExplanationSnapshotAdvice.HEADER);
        var snapshot = mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(51))).header("X-Assistant-Account", "51"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.accountId").value(51))
                .andExpect(jsonPath("$.context.kind").value("RULE_COMPARISON"))
                .andExpect(jsonPath("$.context.market").value("UPBIT:KRW-BTC"))
                .andExpect(jsonPath("$.context.timeframe").value("4h / 1d / 1w")).andReturn();
        var sourceJson = json.readTree(source.getResponse().getContentAsString());
        var captured = json.readTree(snapshot.getResponse().getContentAsString()).path("context");
        assertThat(captured.path("asOf").asString()).isEqualTo(sourceJson.path("asOf").asString());
        var labels = new java.util.ArrayList<String>();
        for (var fact : captured.path("facts")) labels.add(fact.path("label").asString());
        for (String tf : java.util.List.of("4h", "1d", "1w")) {
            assertThat(labels).contains(tf + " 전체 추세 방향 결과", tf + " 매매 시점의 실제 판단", tf + " 매매 시점 진입 제한·대기 사유");
        }
        assertThat(captured.path("facts").size()).isLessThanOrEqualTo(80);
        // This database has no candles: the actual HELD response must still have explanatory reasons, not fabricated scores.
        assertThat(captured.toString()).contains("실제 state HELD", "시점 균형 미제공");
        mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(52))).header("X-Assistant-Account", "52"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTEXT_UNAVAILABLE"));
        mvc.perform(get("/api/me/assistant/contexts/{id}", id).with(user(principal(52))).header("X-Assistant-Account", "51"))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("ACCOUNT_CHANGED"));
    }

    @Test void timingQuestionsStillRequireConsentAndExactlyThreeFields() throws Exception {
        var source = mvc.perform(get("/api/v1/market/timing").with(user(principal(61)))
                        .param("provider", "BINANCE_SPOT").param("symbol", "BTCUSDT"))
                .andExpect(status().isOk()).andReturn();
        String id = source.getResponse().getHeader(ExplanationSnapshotAdvice.HEADER);
        String base = "{\"requestId\":\"d26b274a-b410-49bb-bf11-02b2a3a89ad4\",\"question\":\"일간 기준 비교\",\"consent\":";
        // Match the browser's CSRF header. csrf() alone adds a parameter, which this endpoint deliberately rejects.
        mvc.perform(post("/api/me/assistant/contexts/{id}/messages", id).with(user(principal(61))).with(csrf().asHeader())
                        .header("X-Assistant-Account", "61").contentType("application/json").content(base + "false}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        mvc.perform(post("/api/me/assistant/contexts/{id}/messages", id).with(user(principal(61))).with(csrf().asHeader())
                        .header("X-Assistant-Account", "61").contentType("application/json").content(base + "true,\"timeframe\":\"1d\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post("/api/me/assistant/contexts/{id}/messages", id).with(user(principal(61))).with(csrf().asHeader())
                        .header("X-Assistant-Account", "61").contentType("application/json").content(base + "true}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("NOT_CONFIGURED"));
    }
}
