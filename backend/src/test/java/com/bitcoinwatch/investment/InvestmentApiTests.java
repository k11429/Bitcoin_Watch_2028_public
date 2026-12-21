package com.bitcoinwatch.investment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false","app.derivatives.enabled=false","app.environment.enabled=false","app.history-recovery.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:investment-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class InvestmentApiTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired InvestmentStore store;
    @Autowired ObjectMapper json;
    @MockitoBean InvestmentEvidenceService evidence;
    static final long A=94001,B=94002;
    static final String API="/api/me/investment", HEADER=InvestmentController.HEADER;
    static final String PLAN="""
        {"revision":0,"provider":"UPBIT","coreQuantity":"1.12345678","tradingQuantity":"0.5","cash":"100","otherAssets":"0","maxWeightPercent":"80","lossBudget":"30","feePercent":"0","buyBelow":"105","takeProfit":"120","stopLoss":"90","thesis":"<script>private memo</script>","reviewDate":"2026-09-20"}
        """;
    static final String REQUEST="00000000-0000-4000-8000-000000000001";
    @BeforeEach void prepare() {
        jdbc.update("DELETE FROM investment_decision");
        jdbc.update("DELETE FROM investment_plan");
        jdbc.update("DELETE FROM investment_plan_version");
        jdbc.update("DELETE FROM users WHERE id IN (?,?)",A,B);
        for(long id:new long[]{A,B}) jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role,status,must_change_password) VALUES (?,?,?,'fixture','USER','ACTIVE',FALSE)",id,"investment-"+id,"Fixture");
        when(evidence.capture(any())).thenReturn(InvestmentDecisionEngineTests.evidence("100","READY","NO_ELEVATED_FLAG",70,70,InvestmentDecisionEngineTests.AT.minusSeconds(60)));
    }
    AppUserPrincipal principal(long id) {
        var u=UserAccount.create("investment-"+id,null,"Fixture","fixture",UserRole.USER,false,Instant.now());
        ReflectionTestUtils.setField(u,"id",id);return AppUserPrincipal.from(u);
    }
    String save(String body) throws Exception {
        return mvc.perform(put(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER,A).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString();
    }
    String evaluate(long revision,String request) throws Exception {
        return mvc.perform(post(API+"/evaluate").with(user(principal(A))).with(csrf().asHeader()).header(HEADER,A).contentType("application/json")
                .content("{\"revision\":"+revision+",\"requestId\":\""+request+"\"}")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }
    @Test void authenticationCsrfAccountAndQueryGuards() throws Exception {
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(put(API).with(user(principal(A))).header(HEADER,A).contentType("application/json").content(PLAN)).andExpect(status().isForbidden());
        mvc.perform(get(API).with(user(principal(A))).header(HEADER,B)).andExpect(status().isPreconditionFailed());
        mvc.perform(get(API).with(user(principal(A)))).andExpect(status().isBadRequest());
        mvc.perform(get(API).with(user(principal(A))).header(HEADER,A).param("userId","94002")).andExpect(status().isBadRequest());
    }
    @Test void saveKeepsExactDecimalsAndEmptyOtherAccountAndReadHasNoSideEffects() throws Exception {
        var saved=json.readTree(save(PLAN));
        assertThat(saved.at("/plan/values/coreQuantity").asString()).isEqualTo("1.12345678");
        assertThat(saved.at("/plan/values/averageCost").isNull()).isTrue();
        mvc.perform(get(API).with(user(principal(B))).header(HEADER,B)).andExpect(status().isOk()).andExpect(jsonPath("$.plan").doesNotExist()).andExpect(jsonPath("$.history.length()").value(0));
        mvc.perform(get(API).with(user(principal(A))).header(HEADER,A)).andExpect(status().isOk()).andExpect(jsonPath("$.plan.revision").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_decision",Integer.class)).isZero();
        verifyNoInteractions(evidence);
    }
    @Test void rejectsInvalidNumbersMissingQuantitiesUnknownFieldsAndImpossibleLevels() throws Exception {
        for(String bad:new String[]{PLAN.replace("\"1.12345678\"","1.12345678"),PLAN.replace("\"1.12345678\"","\"-1\""),
                PLAN.replace("\"coreQuantity\":\"1.12345678\",",""),PLAN.replace("\"feePercent\":\"0\"","\"feePercent\":\"5.1\""),
                PLAN.replace("\"stopLoss\":\"90\"","\"stopLoss\":\"105\""),PLAN.replace("\"revision\":0","\"revision\":0,\"userId\":94002"),
                PLAN.replace("2026-09-20","2026-02-30"),PLAN.replace("\"1.12345678\"","\"0.000000001\"")}) {
            mvc.perform(put(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER,A).contentType("application/json").content(bad)).andExpect(status().isBadRequest());
        }
        assertThat(store.plan(A)).isNull();
    }
    @Test void smallestBtcUnitRoundTripsAsPlainDecimalString() throws Exception {
        var saved=json.readTree(save(PLAN.replace("1.12345678","0.00000001")));
        assertThat(saved.at("/plan/values/coreQuantity").asString()).isEqualTo("0.00000001");
        assertThat(store.plan(A).values().coreQuantity()).isEqualByComparingTo("0.00000001");
        assertThat(json.readTree(evaluate(1,REQUEST)).at("/decision/plan/coreQuantity").asString()).isEqualTo("0.00000001");
    }
    @Test void staleWritesConflictAndVersionsAndHistoryRemainImmutable() throws Exception {
        save(PLAN);
        var first=json.readTree(evaluate(1,REQUEST));
        String id=first.at("/decision/id").asString();
        var original=store.decision(A,id);
        assertThat(json.readTree(evaluate(1,REQUEST))).isEqualTo(first);
        verify(evidence,times(1)).capture(any());
        mvc.perform(put(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER,A).contentType("application/json").content(PLAN)).andExpect(status().isConflict());
        save(PLAN.replace("\"revision\":0","\"revision\":1").replace("\"coreQuantity\":\"1.12345678\"","\"coreQuantity\":\"2\""));
        assertThat(store.decision(A,id)).isEqualTo(original);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_plan_version WHERE user_id=?",Integer.class,A)).isEqualTo(2);
        mvc.perform(get(API+"/history/"+id).with(user(principal(B))).header(HEADER,B)).andExpect(status().isNotFound());
        mvc.perform(get(API+"/history/"+id).with(user(principal(A))).header(HEADER,A)).andExpect(status().isOk()).andExpect(jsonPath("$.decision.plan.coreQuantity").value("1.12345678"));
        assertThat(json.readTree(evaluate(1,REQUEST))).isEqualTo(first);
        var second=json.readTree(evaluate(2,"00000000-0000-4000-8000-000000000002"));
        assertThat(second.at("/decision/changes/0").asString()).contains("기준이 변경");
    }
    @Test void idempotencyRevisionMismatchAndFrequentNewRequestsAreRejected() throws Exception {
        save(PLAN);evaluate(1,REQUEST);
        for(var pair:new String[][]{{"2",REQUEST},{"1","00000000-0000-4000-8000-000000000002"}}) {
            mvc.perform(post(API+"/evaluate").with(user(principal(A))).with(csrf().asHeader()).header(HEADER,A).contentType("application/json")
                    .content("{\"revision\":"+pair[0]+",\"requestId\":\""+pair[1]+"\"}"))
                    .andExpect(status().is(pair[0].equals("2")?409:429));
        }
        assertThat(store.history(A)).hasSize(1);
    }
}
