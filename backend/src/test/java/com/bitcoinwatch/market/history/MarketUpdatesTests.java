package com.bitcoinwatch.market.history;

import static com.bitcoinwatch.market.history.MarketHistoryStore.ts;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:market-updates-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class MarketUpdatesTests {
    private static final Instant AT = Instant.parse("2026-09-09T00:00:00Z");
    private static final Instant NOW = AT.plusSeconds(86400);
    private static final long ALICE = 91_001, BOB = 91_002;
    @Autowired MarketUpdatesService service;
    @MockitoSpyBean AnalysisPublicationStore store;
    @MockitoSpyBean PublicationChangeEngine engine;
    @MockitoSpyBean JdbcTemplate jdbc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;

    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(NOW);
        jdbc.update("DELETE FROM market_update_checkpoint");
        for (String table : List.of("market_analysis_publication_zone_event", "market_analysis_publication_candle",
                "market_analysis_publication_observation", "market_analysis_publication_collection", "market_analysis_publication",
                "market_regime_collection", "market_regime_snapshot")) jdbc.update("DELETE FROM " + table);
        jdbc.update("DELETE FROM users WHERE id IN (?,?)", ALICE, BOB);
        for (long id : new long[]{ALICE, BOB}) jdbc.update("""
                INSERT INTO users(id,username,display_name,password_hash,role,status,must_change_password)
                VALUES (?,?,?,'test-only-hash','USER','ACTIVE',FALSE)
                """, id, "updates-" + id, "updates-" + id);
        clearInvocations(store, engine, jdbc);
    }

    private AppUserPrincipal principal(long id) {
        var account = UserAccount.create("updates-" + id, null, "Updates User", "fixture", UserRole.USER, false, AT);
        ReflectionTestUtils.setField(account, "id", id);
        return AppUserPrincipal.from(account);
    }
    private org.springframework.test.web.servlet.request.RequestPostProcessor as(long id) {
        return request -> {
            request.addHeader(MarketUpdatesController.ACCOUNT_HEADER, Long.toString(id));
            return user(principal(id)).postProcessRequest(request);
        };
    }
    private String publication(int slot, String direction) throws Exception {
        return publication(UUID.randomUUID().toString(), AT.plusSeconds(slot * 300L), AT.plusSeconds(slot * 300L),
                MarketUpdatesService.MARKET, AnalysisPublication.KIND, direction);
    }
    private String publication(String id, Instant evaluated, Instant published, String market, String kind, String direction) throws Exception {
        var payload = json.writeValueAsString(Map.ofEntries(Map.entry("id", id), Map.entry("schemaVersion", AnalysisPublication.SCHEMA_VERSION),
                Map.entry("kind", kind), Map.entry("market", market), Map.entry("evaluatedAt", evaluated), Map.entry("publishedAt", published),
                Map.entry("configurationVersion", "fixture-config-v1"), Map.entry("ruleVersions", Map.of("composite", "v1")),
                Map.entry("settings", Map.of()), Map.entry("regime", Map.of("direction", direction, "risk", "NO_ELEVATED_FLAG", "cycle", "MVRV_1_TO_3", "quality", "READY",
                        "areas", List.of(), "inputs", Map.of("derivatives", Map.of("quality", "READY", "providers", List.of()),
                                "environment", Map.of("quality", "READY", "domains", List.of())))),
                Map.entry("inputs", Map.of("zoneEvents", List.of()))));
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        jdbc.update("INSERT INTO market_regime_snapshot(id,evaluated_at,stored_at,market,rule_version,payload_json) VALUES (?,?,?,?,?,'{}')",
                id, ts(evaluated), ts(published), market, "v1");
        jdbc.update("""
                INSERT INTO market_analysis_publication
                (id,schema_version,kind,evaluated_at,published_at,capture_slot,market,snapshot_id,configuration_version,
                 rule_version,summary_text,quality,draft_sha256,payload_sha256,payload_bytes,payload_json)
                VALUES (?,?,?,?,?,?,?,?,?,'v1',?,'READY',?,?,?,?)
                """, id, AnalysisPublication.SCHEMA_VERSION, kind, ts(evaluated), ts(published), ts(evaluated), market, id,
                "fixture-" + id, direction, hash, hash, bytes.length, payload);
        return id;
    }
    private int checkpoints() { return jdbc.queryForObject("SELECT COUNT(*) FROM market_update_checkpoint", Integer.class); }
    private String ackBody(String id) { return "{\"publicationId\":\"" + id + "\"}"; }

    @Test void emptyAndInitialReadNeverWriteOrRunLiveAnalysis() throws Exception {
        assertThat(service.feed(ALICE).status()).isEqualTo("WAITING");
        String latest = publication(0, "UPTREND");
        var feed = service.feed(ALICE);
        assertThat(feed.schemaVersion()).isEqualTo("market-updates-v1");
        assertThat(feed.status()).isEqualTo("BASELINE_REQUIRED");
        assertThat(feed.latest().id()).isEqualTo(latest);
        assertThat(feed.baseline()).isNull();
        assertThat(feed.through()).isNull();
        assertThat(feed.changes()).isEmpty();
        assertThat(checkpoints()).isZero();
        verifyNoInteractions(store, engine);
    }

    @Test void zoneDisplayFieldsAreSerializedWithoutAdvancingCheckpointOrRewritingPublication() throws Exception {
        String baseline = publication(0, "UPTREND"), next = publication(1, "UPTREND");
        service.acknowledge(ALICE, baseline);
        String stored = jdbc.queryForObject("SELECT payload_sha256 FROM market_analysis_publication WHERE id=?", String.class, next);
        var zone = new PublicationChangeEngine.ZoneDetails("SUPPORT", new java.math.BigDecimal("79371.53784"), new java.math.BigDecimal("79769.39016"),
                "USDT", AT.minusSeconds(3600), AT, null, null);
        var change = new PublicationChangeEngine.Change("fixture-change", "ZONE_STATE", "zone.fixture.event.one", "지지 이탈", "BREAK · READY", "CONFIRMED · READY",
                next, AT.plusSeconds(300), AT, true, zone);
        doReturn(new PublicationChangeEngine.Comparison(List.of(change), List.of())).when(engine).compare(any(), any());
        mvc.perform(get("/api/v1/market/updates").with(as(ALICE))).andExpect(status().isOk())
                .andExpect(jsonPath("$.changes[0].zone.lower").value(79371.53784))
                .andExpect(jsonPath("$.changes[0].zone.quoteUnit").value("USDT"))
                .andExpect(jsonPath("$.changes[0].zone.firstOccurredAt").value(AT.minusSeconds(3600).toString()))
                .andExpect(jsonPath("$.changes[0].zone.confirmedAt").value(AT.toString()));
        assertThat(jdbc.queryForObject("SELECT last_publication_id FROM market_update_checkpoint WHERE user_id=?", String.class, ALICE)).isEqualTo(baseline);
        assertThat(jdbc.queryForObject("SELECT payload_sha256 FROM market_analysis_publication WHERE id=?", String.class, next)).isEqualTo(stored);
    }

    @Test void authenticatedPrincipalOwnsTheCursorAndUserIdOverridesAreRejected() throws Exception {
        String baseline = publication(0, "UPTREND");
        mvc.perform(get("/api/v1/market/updates")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(csrf().asHeader()).contentType("application/json").content(ackBody(baseline)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).contentType("application/json").content(ackBody(baseline)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/market/updates?userId=" + BOB).with(as(ALICE))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json")
                .content("{\"publicationId\":\"" + baseline + "\",\"userId\":" + BOB + "}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/market/updates/acknowledgement?userId=" + BOB).with(as(ALICE)).with(csrf().asHeader())
                .contentType("application/json").content(ackBody(baseline))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json").content(ackBody(baseline)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.publicationId").value(baseline)).andExpect(jsonPath("$.advanced").value(true));
        mvc.perform(get("/api/v1/market/updates").with(as(BOB)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("BASELINE_REQUIRED"));
        assertThat(jdbc.queryForObject("SELECT user_id FROM market_update_checkpoint", Long.class)).isEqualTo(ALICE);
        assertThat(service.feed(ALICE).baseline().id()).isEqualTo(baseline);
        mvc.perform(get("/api/v1/market/updates").with(user("untyped-principal"))).andExpect(status().isUnauthorized());
    }

    @Test void missingExpectedAccountHeaderRejectsGetAndPostBeforeReadingOrWritingAccountState() throws Exception {
        String first = publication(0, "UPTREND");
        mvc.perform(get("/api/v1/market/updates").with(user(principal(ALICE))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_MARKET_UPDATES_REQUEST"));
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(user(principal(ALICE))).with(csrf().asHeader())
                .contentType("application/json").content(ackBody(first)))
                .andExpect(status().isBadRequest());
        assertThat(checkpoints()).isZero();
        verifyNoInteractions(store, engine);
    }

    @Test void changedSessionOrForgedExpectedAccountCannotReadAnotherFeedOrMoveAnyCursor() throws Exception {
        String first = publication(0, "UPTREND"), latest = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        clearInvocations(store, engine);
        // An A tab with B's newer session and attempts to use B's header with A's session both fail.
        for (long sessionId : new long[]{ALICE, BOB}) {
            String expectedId = Long.toString(sessionId == ALICE ? BOB : ALICE);
            mvc.perform(get("/api/v1/market/updates").with(user(principal(sessionId)))
                    .header(MarketUpdatesController.ACCOUNT_HEADER, expectedId))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MARKET_UPDATES_ACCOUNT_CHANGED"))
                    .andExpect(jsonPath("$.baseline").doesNotExist()).andExpect(jsonPath("$.userId").doesNotExist());
            mvc.perform(post("/api/v1/market/updates/acknowledgement").with(user(principal(sessionId))).with(csrf().asHeader())
                    .header(MarketUpdatesController.ACCOUNT_HEADER, expectedId).contentType("application/json").content(ackBody(latest)))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("MARKET_UPDATES_ACCOUNT_CHANGED"))
                    .andExpect(jsonPath("$.publicationId").doesNotExist());
        }
        mvc.perform(get("/api/v1/market/updates").with(user(principal(ALICE)))
                .header(MarketUpdatesController.ACCOUNT_HEADER, "0" + ALICE))
                .andExpect(status().isConflict());
        assertThat(checkpoints()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT last_publication_id FROM market_update_checkpoint WHERE user_id=?", String.class, ALICE)).isEqualTo(first);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_update_checkpoint WHERE user_id=?", Integer.class, BOB)).isZero();
        verifyNoInteractions(store, engine);
    }

    @Test void unchangedPublicationsStillAdvanceThroughAndRoundTripsAreNotCollapsed() throws Exception {
        String first = publication(0, "UPTREND");
        service.acknowledge(ALICE, first);
        String unchanged = publication(1, "UPTREND");
        var same = service.feed(ALICE);
        assertThat(same.comparedPublications()).isEqualTo(1);
        assertThat(same.changes()).isEmpty();
        assertThat(same.through().id()).isEqualTo(unchanged);
        String down = publication(2, "DOWNTREND"), up = publication(3, "UPTREND");
        var changes = service.feed(ALICE);
        assertThat(changes.comparedPublications()).isEqualTo(3);
        assertThat(changes.changes()).extracting(PublicationChangeEngine.Change::publicationId).containsExactly(down, up);
        assertThat(changes.changes()).extracting(PublicationChangeEngine.Change::after).containsExactly("DOWNTREND", "UPTREND");
        assertThat(changes.changes()).extracting(PublicationChangeEngine.Change::kind).containsExactly("STATE", "STATE");
        assertThat(changes.changes()).extracting(PublicationChangeEngine.Change::key).containsOnly("regime.direction");
        assertThat(changes.changes()).extracting(PublicationChangeEngine.Change::id).doesNotHaveDuplicates();
        assertThat(service.feed(ALICE).changes()).isEqualTo(changes.changes());
        assertThat(service.feed(ALICE).baseline().id()).isEqualTo(first);
    }

    @Test void tenComparisonPagesLoadAtMostElevenBodiesAndResumeAtTheAcknowledgedThrough() throws Exception {
        String first = publication(0, "UPTREND");
        service.acknowledge(ALICE, first);
        var ids = new java.util.ArrayList<String>();
        for (int index = 1; index <= 12; index++) ids.add(publication(index, index % 2 == 0 ? "UPTREND" : "DOWNTREND"));
        clearInvocations(store, engine);
        var page = service.feed(ALICE);
        assertThat(page.comparedPublications()).isEqualTo(10);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.through().id()).isEqualTo(ids.get(9));
        assertThat(page.latest().id()).isEqualTo(ids.getLast());
        verify(store, times(11)).publication(anyString());
        verify(engine, times(10)).compare(any(), any());
        service.acknowledge(ALICE, page.through().id());
        var next = service.feed(ALICE);
        assertThat(next.comparedPublications()).isEqualTo(2);
        assertThat(next.hasMore()).isFalse();
        assertThat(next.through().id()).isEqualTo(ids.getLast());
        assertThat(next.changes()).extracting(PublicationChangeEngine.Change::publicationId).containsExactly(ids.get(10), ids.get(11));
    }

    @Test void timestampTiesUseAscendingIdConsistentlyForLatestPagingAndAckMonotonicity() throws Exception {
        String a = "00000000-0000-0000-0000-000000000001", b = "00000000-0000-0000-0000-000000000002";
        publication(b, AT, AT, MarketUpdatesService.MARKET, AnalysisPublication.KIND, "DOWNTREND");
        publication(a, AT, AT, MarketUpdatesService.MARKET, AnalysisPublication.KIND, "UPTREND");
        assertThat(service.feed(ALICE).latest().id()).isEqualTo(b);
        service.acknowledge(ALICE, a);
        var feed = service.feed(ALICE);
        assertThat(feed.comparedPublications()).isEqualTo(1);
        assertThat(feed.through().id()).isEqualTo(b);
        var latest = service.acknowledge(ALICE, b);
        assertThat(service.acknowledge(ALICE, a)).isEqualTo(new MarketUpdatesService.Ack(b, latest.acknowledgedAt(), false));
    }

    @Test void duplicateAndLateOlderAckRetainTheNewerIdAndOriginalAcknowledgementTime() throws Exception {
        String old = publication(0, "UPTREND"), latest = publication(1, "DOWNTREND");
        var first = service.acknowledge(ALICE, latest);
        when(clock.instant()).thenReturn(NOW.plusSeconds(60));
        assertThat(service.acknowledge(ALICE, latest)).isEqualTo(new MarketUpdatesService.Ack(latest, first.acknowledgedAt(), false));
        assertThat(service.acknowledge(ALICE, old)).isEqualTo(new MarketUpdatesService.Ack(latest, first.acknowledgedAt(), false));
        assertThat(checkpoints()).isEqualTo(1);
        assertThat(service.feed(ALICE).comparedPublications()).isZero();
    }

    @Test void accountsKeepIndependentAcknowledgementsAndUnreadRanges() throws Exception {
        String first = publication(0, "UPTREND"), latest = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        service.acknowledge(BOB, latest);
        assertThat(service.feed(ALICE).baseline().id()).isEqualTo(first);
        assertThat(service.feed(ALICE).comparedPublications()).isEqualTo(1);
        assertThat(service.feed(BOB).baseline().id()).isEqualTo(latest);
        assertThat(service.feed(BOB).comparedPublications()).isZero();
        assertThat(checkpoints()).isEqualTo(2);
    }

    @Test void concurrentFirstAcksCreateOneRowAndCannotRegressTheCursor() throws Exception {
        String old = publication(0, "UPTREND"), latest = publication(1, "DOWNTREND");
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> { gate.await(); return service.acknowledge(ALICE, latest); });
            var right = pool.submit(() -> { gate.await(); return service.acknowledge(ALICE, old); });
            gate.countDown();
            left.get(10, TimeUnit.SECONDS);
            right.get(10, TimeUnit.SECONDS);
        }
        assertThat(checkpoints()).isEqualTo(1);
        assertThat(service.feed(ALICE).baseline().id()).isEqualTo(latest);
    }

    @Test void invalidUnknownWrongMarketKindAndFuturePublicationsCannotBeAcknowledgedOrCompared() throws Exception {
        String good = publication(0, "UPTREND");
        String wrongMarket = publication(UUID.randomUUID().toString(), AT.plusSeconds(300), AT.plusSeconds(300), "UPBIT:KRW-BTC", AnalysisPublication.KIND, "UPTREND");
        String wrongKind = publication(UUID.randomUUID().toString(), AT.plusSeconds(600), AT.plusSeconds(600), MarketUpdatesService.MARKET, "MANUAL", "UPTREND");
        String future = publication(UUID.randomUUID().toString(), NOW.plusSeconds(300), NOW.plusSeconds(300), MarketUpdatesService.MARKET, AnalysisPublication.KIND, "UPTREND");
        String notYetPublished = publication(UUID.randomUUID().toString(), AT.plusSeconds(900), NOW.plusSeconds(1), MarketUpdatesService.MARKET, AnalysisPublication.KIND, "UPTREND");
        for (String invalid : List.of("not-a-uuid", wrongMarket, wrongKind, future, notYetPublished))
            mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json").content(ackBody(invalid)))
                    .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json")
                .content(ackBody(UUID.randomUUID().toString()))).andExpect(status().isNotFound());
        assertThat(checkpoints()).isZero();
        assertThat(service.feed(ALICE).latest().id()).isEqualTo(good);
        service.acknowledge(ALICE, good);
        String current = publication(4, "DOWNTREND");
        assertThat(service.feed(ALICE).changes()).extracting(PublicationChangeEngine.Change::publicationId).containsExactly(current);
    }

    @Test void missingOrCorruptBaselineHasNoThroughAndExplicitLatestAckCanResetTheBaseline() throws Exception {
        String first = publication(0, "UPTREND"), latest = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        doReturn(Optional.empty()).when(store).publication(first);
        assertThat(service.feed(ALICE).status()).isEqualTo("BASELINE_UNAVAILABLE");
        assertThat(service.feed(ALICE).through()).isNull();
        doCallRealMethod().when(store).publication(first);
        jdbc.update("UPDATE market_analysis_publication SET payload_json='{}' WHERE id=?", first);
        var feed = service.feed(ALICE);
        assertThat(feed.status()).isEqualTo("BASELINE_UNAVAILABLE");
        assertThat(feed.comparedPublications()).isZero();
        assertThat(feed.changes()).isEmpty();
        assertThat(feed.through()).isNull();
        assertThat(service.acknowledge(ALICE, latest).advanced()).isTrue();
        assertThat(service.feed(ALICE).status()).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT payload_json FROM market_analysis_publication WHERE id=?", String.class, first)).isEqualTo("{}");
    }

    @Test void corruptNextPublicationFailsTheWholePageAndCannotAdvanceTheCursor() throws Exception {
        String first = publication(0, "UPTREND"), next = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        jdbc.update("UPDATE market_analysis_publication SET payload_json='{}' WHERE id=?", next);
        mvc.perform(get("/api/v1/market/updates").with(as(ALICE)))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("MARKET_UPDATES_STORAGE_UNAVAILABLE"));
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json").content(ackBody(next)))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT last_publication_id FROM market_update_checkpoint WHERE user_id=?", String.class, ALICE)).isEqualTo(first);
    }

    @Test void storageFailureDoesNotExposeInternalDetailsOrReplaceTheCursor() throws Exception {
        String first = publication(0, "UPTREND"), next = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        doThrow(new DataAccessResourceFailureException("password=secret; SQL database internals"))
                .when(store).publication(next);
        mvc.perform(get("/api/v1/market/updates").with(as(ALICE)))
                .andExpect(status().isServiceUnavailable()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("password"))));
        mvc.perform(post("/api/v1/market/updates/acknowledgement").with(as(ALICE)).with(csrf().asHeader()).contentType("application/json").content(ackBody(next)))
                .andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT last_publication_id FROM market_update_checkpoint WHERE user_id=?", String.class, ALICE)).isEqualTo(first);
    }

    @Test void failureAfterCheckpointUpdateRollsBackTheTransaction() throws Exception {
        String first = publication(0, "UPTREND"), next = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        doAnswer(invocation -> { invocation.callRealMethod(); throw new DataAccessResourceFailureException("commit fixture failure"); })
                .when(jdbc).update(startsWith("UPDATE market_update_checkpoint"), any(Object[].class));
        assertThatThrownBy(() -> service.acknowledge(ALICE, next)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(jdbc.queryForObject("SELECT last_publication_id FROM market_update_checkpoint WHERE user_id=?", String.class, ALICE)).isEqualTo(first);
    }

    @Test void failedFirstInsertRollsBackWithoutCreatingAnAcknowledgedBaseline() throws Exception {
        String first = publication(0, "UPTREND");
        doAnswer(invocation -> { invocation.callRealMethod(); throw new DataAccessResourceFailureException("commit fixture failure"); })
                .when(jdbc).update(startsWith("INSERT INTO market_update_checkpoint"), any(Object[].class));
        assertThatThrownBy(() -> service.acknowledge(ALICE, first)).isInstanceOf(DataAccessResourceFailureException.class);
        assertThat(checkpoints()).isZero();
        assertThat(service.feed(ALICE).status()).isEqualTo("BASELINE_REQUIRED");
    }

    @Test void aNewPublicationDuringBodyLoadingCannotMoveThePageUpperBoundary() throws Exception {
        String first = publication(0, "UPTREND"), second = publication(1, "DOWNTREND");
        service.acknowledge(ALICE, first);
        var once = new java.util.concurrent.atomic.AtomicBoolean();
        doAnswer(invocation -> {
            if (once.compareAndSet(false, true)) try (var pool = Executors.newSingleThreadExecutor()) {
                pool.submit(() -> publication(2, "UPTREND")).get(10, TimeUnit.SECONDS);
            }
            return invocation.callRealMethod();
        }).when(store).publication(first);
        var feed = service.feed(ALICE);
        assertThat(feed.latest().id()).isEqualTo(second);
        assertThat(feed.through().id()).isEqualTo(second);
        assertThat(feed.comparedPublications()).isEqualTo(1);
        assertThat(feed.hasMore()).isFalse();
        assertThat(service.feed(ALICE).comparedPublications()).isEqualTo(2);
    }
}
