package com.bitcoinwatch.market.flow;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false"})
@AutoConfigureMockMvc
@Transactional
class MarketFlowApiTests {
    @Autowired MockMvc mvc;
    @Autowired MarketFlowStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired FlowExternalStore external;
    @Autowired FlowTapeStore tape;
    @Autowired MarketFlowService service;
    @Test void pagedClosedHistoryRequiresLoginAndBounds() throws Exception {
        mvc.perform(get("/api/v1/market/btc/assessment-history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/btc/assessment-history?page=0").with(user("viewer"))).andExpect(status().isOk()).andExpect(jsonPath("$.rows.length()").value(0)).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get("/api/v1/market/btc/assessment-history?page=-1").with(user("viewer"))).andExpect(status().isBadRequest());
    }
    @Test void completeCurrentReportFitsAiContext(){var context=new com.bitcoinwatch.assistant.ExplanationContextFactory(json).from(service.report());assertThat(context.facts()).hasSizeLessThanOrEqualTo(80);assertThat(context.facts().stream().mapToInt(f->f.text().length()).sum()).isLessThanOrEqualTo(40000);}
    @Test void externalWritesRequireAdminCsrfAndPreserveRevisions() throws Exception {
        var i=FlowExternalTests.input("WHALE_BALANCE",100,Instant.parse("2026-09-20T00:00:00Z"),"v1");var body=json.writeValueAsString(i);
        mvc.perform(get("/api/v1/market/btc/external-evidence")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/market/btc/external-evidence").with(user("viewer")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/market/btc/external-evidence").with(user("admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/market/btc/external-evidence").with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1));
        mvc.perform(post("/api/v1/admin/market/btc/external-evidence").with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        assertThat(external.entries(i.publishedAt())).isEmpty();
    }
    @Test void minuteStorageIsImmutableAndLateGapDoesNotRewriteIt(){
        var at=Instant.parse("2026-09-20T00:00:00Z");var b=new FlowTape.Bucket("BINANCE_SPOT",at,false);var first=b.finish(at.plusSeconds(75));tape.save(List.of(first));
        b.add(new FlowTape.Trade("a",at,true,BigDecimal.ONE,BigDecimal.TEN,false));tape.save(List.of(b.finish(at.plusSeconds(80))));
        assertThat(tape.minutes("BINANCE_SPOT",at,at.plusSeconds(60),at.plusSeconds(90))).containsExactly(first);
        assertThat(tape.minutes("BINANCE_SPOT",at,at.plusSeconds(60),at.plusSeconds(70))).isEmpty();
        tape.gap("BINANCE_SPOT",at,at.plusSeconds(59),at.plusSeconds(90),"LATE_EVENT");
        assertThat(tape.windows(at.plusSeconds(3600),at.plusSeconds(3600)).stream().filter(w->w.stream().equals("BINANCE_SPOT")&&w.hours()==1).findFirst().orElseThrow().status()).isEqualTo("GAP");
    }
    @Test void newVersionReplayAndAiContextRemainWithinBudget(){
        var input=FlowRulesTests.input(List.of(),List.of());var a=new MarketFlowEngine().evaluate(input);store.save(input,a,"HOURLY_PREVIEW",FlowRulesTests.END);
        var saved=store.find(store.history().getFirst().id()).orElseThrow();assertThat(new MarketFlowEngine().evaluate(saved.inputs())).isEqualTo(saved.assessment());
        var report=new MarketFlowService.Report(a,List.of(),"DISABLED",null,List.of(),List.of());var context=new com.bitcoinwatch.assistant.ExplanationContextFactory(json).from(report);
        assertThat(context.kind()).isEqualTo("MARKET_FLOW");assertThat(context.facts()).hasSizeLessThanOrEqualTo(80);assertThat(context.facts().stream().mapToInt(f->f.text().length()).sum()).isLessThanOrEqualTo(40000);
    }
    static final String BODY="""
            {"tradeDate":"2026-09-17","status":"REPORTED","netUsd":1000000,"completeCoverage":true,
             "publishedAt":"2026-09-17T21:00:00Z","sourceUrl":"https://farside.co.uk/btc/","note":"source checked","expectedRevision":0}
            """;
    @Test void allReadsRequireLogin() throws Exception {
        mvc.perform(get("/api/v1/market/btc/assessment")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/btc/assessment-history/"+UUID.randomUUID())).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/btc/etf-revisions/2026-09-17")).andExpect(status().isUnauthorized());
    }
    @Test void readIsNoStoreAndNeverAppendsHistory() throws Exception {
        int before=jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_assessment",Integer.class);
        mvc.perform(get("/api/v1/market/btc/assessment").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.collectorStatus").value("DISABLED"))
                .andExpect(jsonPath("$.current.state").value("INSUFFICIENT_DATA")).andExpect(jsonPath("$.current.includedInScores").value(false))
                .andExpect(jsonPath("$.current.evidence.length()").value(56));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_flow_assessment",Integer.class)).isEqualTo(before);
    }
    @Test void writeRequiresAdminAndCsrf() throws Exception {
        mvc.perform(post("/api/v1/admin/market/btc/etf").with(user("viewer")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/market/btc/etf").with(user("admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
    }
    @Test void adminEntryIsDurableAndConflictPreventsBlindOverwrite() throws Exception {
        mvc.perform(post("/api/v1/admin/market/btc/etf").with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk()).andExpect(jsonPath("$.revision").value(1)).andExpect(jsonPath("$.availableAt").isNotEmpty());
        mvc.perform(post("/api/v1/admin/market/btc/etf").with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/market/btc/etf-revisions/2026-09-17").with(user("viewer"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
    }
    @Test void pendingZeroRejectedThroughRealController() throws Exception {
        mvc.perform(post("/api/v1/admin/market/btc/etf").with(user("admin").roles("ADMIN")).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("REPORTED","PENDING").replace("1000000","0").replace("true","false"))).andExpect(status().isBadRequest());
    }
    @Test void revisionPreservesOriginalAndDoesNotBackdateAvailability(){
        var day=LocalDate.parse("2026-09-17");var published=Instant.parse("2026-09-17T21:00:00Z");
        var first=store.addEtf(new MarketFlowStore.EtfInput(day,"REPORTED",BigDecimal.ONE,true,published,"https://farside.co.uk/btc/","first",0),"test-admin");
        store.addEtf(new MarketFlowStore.EtfInput(day,"REVISED",BigDecimal.TEN,true,published,"https://farside.co.uk/btc/","corrected total",1),"test-admin");
        var all=store.etfRevisions(day);assertThat(all).hasSize(2);assertThat(all.get(1).netUsd()).isEqualByComparingTo("1");assertThat(all.getFirst().netUsd()).isEqualByComparingTo("10");
        assertThat(first.availableAt()).isAfter(published);assertThat(store.etfAt(published)).noneMatch(e->e.tradeDate().equals(day));
    }
    @Test void savedAssessmentCanBeReplayedAndSlotIsIdempotent() throws Exception {
        var input=MarketFlowEngineTests.empty();var engine=new MarketFlowEngine();var result=engine.evaluate(input);var slot=input.asOf().truncatedTo(java.time.temporal.ChronoUnit.HOURS);
        store.save(input,result,"HOURLY_PREVIEW",slot);store.save(input,result,"HOURLY_PREVIEW",slot);
        assertThat(store.history()).hasSize(1);var saved=store.find(store.history().getFirst().id()).orElseThrow();
        assertThat(engine.evaluate(saved.inputs())).isEqualTo(saved.assessment());assertThat(saved.assessment()).isEqualTo(result);
        assertThat(saved.record().inputHash()).isEqualTo(MarketFlowStore.hash(json.writeValueAsString(input)));
        mvc.perform(get("/api/v1/market/btc/assessment-history/"+saved.record().id()).with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.assessment.version").value(MarketFlowEngine.VERSION));
    }
    @Test void oldEtfCorrectionDoesNotMutateAlreadyRecordedEvidence(){
        var input=MarketFlowEngineTests.empty();var result=new MarketFlowEngine().evaluate(input);store.save(input,result,"HOURLY_PREVIEW",input.asOf().truncatedTo(java.time.temporal.ChronoUnit.HOURS));
        store.addEtf(new MarketFlowStore.EtfInput(LocalDate.parse("2026-09-17"),"REPORTED",BigDecimal.TEN,true,Instant.parse("2026-09-17T21:00:00Z"),"https://farside.co.uk/btc/","first",0),"test-admin");
        assertThat(store.find(store.history().getFirst().id()).orElseThrow().assessment()).isEqualTo(result);
    }
}
