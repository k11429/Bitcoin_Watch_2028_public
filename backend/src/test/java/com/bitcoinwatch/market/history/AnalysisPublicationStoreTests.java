package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.Inputs;
import com.bitcoinwatch.analysis.regime.CompositeRegimeEngine;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.market.derivatives.DerivativesEngine;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.market.derivatives.FundingSchedule;
import com.bitcoinwatch.market.environment.EnvironmentEngine;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.history.AnalysisPublication.*;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:publication-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AnalysisPublicationStoreTests {
    @MockitoSpyBean AnalysisPublicationStore store;
    @Autowired MarketHistoryStore history;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    private final Instant at = Instant.parse("2026-09-03T00:00:01.123456Z");

    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(at);
        for (String table : List.of("market_analysis_publication_zone_event", "market_analysis_publication_candle",
                "market_analysis_publication_observation", "market_analysis_publication_collection", "market_analysis_publication",
                "market_regime_collection", "market_regime_snapshot", "market_collection_observation", "market_observation_version", "market_collection_run",
                "market_zone_event", "market_candles")) jdbc.update("DELETE FROM " + table);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=NULL,last_success_at=NULL,last_status=NULL,snapshot_json=NULL");
    }
    private CompositeRegimeContext regime(Instant evaluated, EnvironmentSnapshot source) {
        var env = new EnvironmentEngine().analyze(source == null ? Map.of() : Map.of("FRED_VIX",
                new EnvironmentEngine.Observation(true, source, source.receivedAt(), null)), evaluated, false);
        return new CompositeRegimeEngine().analyze(new Inputs(evaluated, "BINANCE_SPOT:BTCUSDT",
                new TrendStateEngine().analyze(Map.of(), evaluated),
                new DerivativesEngine().analyze(Map.of(), evaluated, Duration.ofMinutes(3)), env, false));
    }
    private Draft draft(Instant evaluated, EnvironmentSnapshot source, List<String> ids, List<String> notes) {
        return new Draft(regime(evaluated, source), new IndicatorDynamicsService.Report(evaluated, "indicator-dynamics-v1.2", false, List.of(), "stored explanation"),
                List.of(), List.of(), ids, Map.of("captureInterval", "5m", "candlePolicy", "closed-only"), notes);
    }
    private EnvironmentSnapshot vix(Instant received) {
        return new EnvironmentSnapshot("FRED_VIX", received,
                Map.of("VIX", List.of(new EnvironmentSnapshot.Point(at.minus(Duration.ofDays(2)), at.minus(Duration.ofDays(1)), new BigDecimal("20.12345678901234567890123456789")))),
                "CBOE", "https://example.test/vix", List.of());
    }
    private int count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class); }
    private void emptyPublicationsAndSnapshots() {
        assertThat(count("market_analysis_publication")).isZero();
        assertThat(count("market_regime_snapshot")).isZero();
    }

    @Test void publicationFreezesExactInputsSourceVersionsAndRuleConfiguration() throws Exception {
        var source = vix(at.minusSeconds(1));
        history.saveEnvironment(source, source.receivedAt());
        var input = draft(at, source, List.of(), List.of("당시 보류 사유"));
        var saved = store.save(input);
        var detail = store.publication(saved.id()).orElseThrow();
        assertThat(detail.path("schemaVersion").asString()).isEqualTo("analysis-publication-v1");
        assertThat(detail.path("kind").asString()).isEqualTo("SCHEDULED_CAPTURE");
        assertThat(detail.path("regime")).isEqualTo(json.valueToTree(input.regime()));
        assertThat(detail.path("dynamics")).isEqualTo(json.valueToTree(input.dynamics()));
        assertThat(detail.path("notes").get(0).asString()).isEqualTo("당시 보류 사유");
        assertThat(detail.path("inputs").path("collectionRunIds").size()).isEqualTo(1);
        assertThat(detail.path("inputs").path("observationVersions").size()).isEqualTo(1);
        assertThat(detail.path("inputs").path("observationVersions").get(0).path("value").decimalValue()).isEqualByComparingTo("20.12345678901234567890123456789");
        assertThat(detail.path("configurationVersion").asString()).startsWith("sha256:");
        assertThat(detail.path("ruleVersions").path("trend").asString()).isEqualTo("trend-v2.1");
        assertThat(saved.payloadBytes()).isPositive().isLessThan(AnalysisPublicationStore.MAX_PAYLOAD_BYTES);
        assertThat(saved.payloadSha256()).hasSize(64);
        assertThat(count("market_analysis_publication_observation")).isEqualTo(1);
        assertThat(count("market_analysis_publication_collection")).isEqualTo(1);
        mvc.perform(get("/api/v1/market/history/publications/" + saved.id()).with(user("viewer")))
                .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("20.12345678901234567890123456789")));
    }
    @Test void retryKeepsOriginalIdPublishedTimeAndPayload() {
        var input = draft(at, null, List.of(), List.of());
        var first = store.save(input);
        var payload = store.publication(first.id()).orElseThrow();
        when(clock.instant()).thenReturn(at.plusSeconds(600));
        assertThat(store.save(input)).isEqualTo(first);
        assertThat(store.publication(first.id()).orElseThrow()).isEqualTo(payload);
        assertThat(store.findInSlot(input.regime().market(), at.plusSeconds(100))).contains(first);
        assertThat(store.findInSlot(input.regime().market(), at.plusSeconds(300))).isEmpty();
        assertThat(count("market_analysis_publication")).isEqualTo(1);
    }
    @Test void sameSlotConflictingDraftCannotOverwriteOrCreateAnotherSnapshot() {
        var original = store.save(draft(at, null, List.of(), List.of("original")));
        var payload = store.publication(original.id()).orElseThrow();
        when(clock.instant()).thenReturn(at.plusSeconds(1));
        assertThatThrownBy(() -> store.save(draft(at.plusSeconds(1), null, List.of(), List.of("changed"))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("conflicting input");
        assertThat(store.publication(original.id()).orElseThrow()).isEqualTo(payload);
        assertThat(count("market_regime_snapshot")).isEqualTo(1);
    }
    @Test void concurrentSameDraftPublishesOnlyOnce() throws Exception {
        var input = draft(at, null, List.of(), List.of());
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> store.save(input));
            var second = pool.submit(() -> store.save(input));
            assertThat(first.get()).isEqualTo(second.get());
        }
        assertThat(count("market_analysis_publication")).isEqualTo(1);
    }
    @Test void unknownObservationRollsBackPublicationAndNewRegimeSnapshot() {
        assertThatThrownBy(() -> store.save(draft(at, null, List.of("00000000-0000-0000-0000-000000000001"), List.of())))
                .isInstanceOf(IllegalStateException.class);
        emptyPublicationsAndSnapshots();
    }
    @Test void unpersistedCurrentSourceRollsBackPublicationAndSnapshot() {
        assertThatThrownBy(() -> store.save(draft(at, vix(at), List.of(), List.of()))).isInstanceOf(IllegalStateException.class);
        emptyPublicationsAndSnapshots();
    }
    @Test void futureReceiptOrPublicationCannotLeakIntoEarlierEvidence() {
        when(clock.instant()).thenReturn(at.plusSeconds(60));
        String later = history.savePoint(new HistoryObservation("CBOE", "VIX", "US_MACRO", "index", "v1", "daily", "test",
                at.minusSeconds(10), at.minusSeconds(10), BigDecimal.TEN, at.plusSeconds(1)));
        assertThatThrownBy(() -> store.save(draft(at, null, List.of(later), List.of()))).isInstanceOf(IllegalStateException.class);
        emptyPublicationsAndSnapshots();
        String unpublished = history.savePoint(new HistoryObservation("CBOE", "VIX", "US_MACRO", "index", "v1", "daily", "test",
                at.minusSeconds(20), at.minusSeconds(20), BigDecimal.ONE, at.minusSeconds(1)));
        jdbc.update("UPDATE market_observation_version SET published_at=? WHERE id=?", MarketHistoryStore.ts(at.plusSeconds(1)), unpublished);
        assertThatThrownBy(() -> store.save(draft(at, null, List.of(unpublished), List.of()))).isInstanceOf(IllegalStateException.class);
        emptyPublicationsAndSnapshots();
    }
    @Test void oversizedPayloadIsRejectedAtomicallyWithoutTruncation() {
        assertThatThrownBy(() -> store.save(draft(at, null, List.of(), List.of("x".repeat(AnalysisPublicationStore.MAX_PAYLOAD_BYTES)))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no evidence was truncated");
        emptyPublicationsAndSnapshots();
    }
    private CandleVersion candle() {
        Instant open = at.minusSeconds(14401), close = at.minusSeconds(1), received = at.minusNanos(1_000);
        jdbc.update("""
                INSERT INTO market_candles (id,provider,symbol,timeframe,open_time,close_time,open_price,high_price,low_price,close_price,
                  base_volume,quote_volume,closed,source,event_time,received_at)
                VALUES (400,'BINANCE_SPOT','BTCUSDT','HOUR_4',?,?,?,?,?,?,?,?,TRUE,'REST',?,?)
                """, MarketHistoryStore.ts(open), MarketHistoryStore.ts(close), BigDecimal.TEN, new BigDecimal("12"), BigDecimal.ONE,
                new BigDecimal("11"), new BigDecimal("123.45"), BigDecimal.ZERO, MarketHistoryStore.ts(close), MarketHistoryStore.ts(received));
        return store.candleVersion("4h", 400L, new PriceBar(open, BigDecimal.TEN, new BigDecimal("12"), BigDecimal.ONE,
                new BigDecimal("11"), new BigDecimal("123.45")), close, true, received);
    }
    @Test void candleValueVersionStaysFrozenAfterMutableSourceCorrection() {
        var candle = candle(); var base = draft(at, null, List.of(), List.of());
        var input = new Draft(base.regime(), base.dynamics(), List.of(candle), List.of(), List.of(), base.settings(), base.notes());
        var publication = store.save(input);
        var before = store.publication(publication.id()).orElseThrow();
        jdbc.update("UPDATE market_candles SET close_price=10 WHERE id=400");
        assertThat(store.publication(publication.id()).orElseThrow()).isEqualTo(before);
        assertThat(before.path("inputs").path("candles").get(0).path("bar").path("close").decimalValue()).isEqualByComparingTo("11");
        assertThat(count("market_analysis_publication_candle")).isEqualTo(1);
        Instant next = at.plusSeconds(300); when(clock.instant()).thenReturn(next);
        var later = draft(next, null, List.of(), List.of());
        assertThatThrownBy(() -> store.save(new Draft(later.regime(), later.dynamics(), List.of(candle), List.of(), List.of(), later.settings(), List.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("unpersisted candle");
        assertThat(count("market_regime_snapshot")).isEqualTo(1);
    }
    @Test void rawJsonReadNeverAddsCurrentDefaultsOrRewritesAnOldVersion() throws Exception {
        var publication = store.save(draft(at, null, List.of(), List.of()));
        String historical = "{\"schemaVersion\":\"analysis-publication-v0\",\"regime\":{\"summary\":\"저장 당시 문구\"},\"unknownFutureField\":1.234567890123456789}";
        replaceHistoricalFixture(publication.id(), historical);
        mvc.perform(get("/api/v1/market/history/publications/" + publication.id()).with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.schemaVersion").value("analysis-publication-v0"))
                .andExpect(jsonPath("$.regime.summary").value("저장 당시 문구"))
                .andExpect(jsonPath("$.regime.inputs").doesNotExist()).andExpect(jsonPath("$.ruleVersions").doesNotExist());
        assertThat(store.publication(publication.id()).orElseThrow()).isEqualTo(json.reader()
                .with(tools.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(historical));
        assertThat(jdbc.queryForObject("SELECT payload_json FROM market_analysis_publication WHERE id=?", String.class, publication.id())).isEqualTo(historical);
    }
    @Test void endpointsAreAuthenticatedReadOnlyBoundedAndNotFoundIsDistinct() throws Exception {
        mvc.perform(get("/api/v1/market/history/publications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/publications/00000000-0000-0000-0000-000000000000")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/publications").with(user("viewer"))).andExpect(status().isOk()).andExpect(content().json("[]"));
        for (String limit : List.of("0", "101", "not-an-integer"))
            mvc.perform(get("/api/v1/market/history/publications?limit=" + limit).with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/publications/not-a-uuid").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/publications/00000000-0000-0000-0000-000000000000").with(user("viewer"))).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/market/history/publications").with(user("viewer")))
                .andExpect(status().isForbidden());
        emptyPublicationsAndSnapshots();
    }
    @Test void databaseFailureIs503AndDoesNotExposeSqlOrCredentials() throws Exception {
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("password=hidden SQL host details"))
                .when(store).publications(20);
        mvc.perform(get("/api/v1/market/history/publications").with(user("viewer"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("PUBLICATION_STORAGE_UNAVAILABLE"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("password"))));
    }
    @Test void corruptedStoredPayloadFailsSafelyInsteadOfRecomputingOrServingIt() throws Exception {
        var publication = store.save(draft(at, null, List.of(), List.of()));
        jdbc.update("UPDATE market_analysis_publication SET payload_json='{}' WHERE id=?", publication.id());
        mvc.perform(get("/api/v1/market/history/publications/" + publication.id()).with(user("viewer")))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("PUBLICATION_STORAGE_UNAVAILABLE"));
        assertThat(count("market_analysis_publication")).isEqualTo(1);
    }
    @Test void retryCannotReportCorruptedExistingPublicationAsSuccessful() {
        var input = draft(at, null, List.of(), List.of());
        var publication = store.save(input);
        jdbc.update("UPDATE market_analysis_publication SET payload_json='{}' WHERE id=?", publication.id());
        assertThatThrownBy(() -> store.save(input)).isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
        assertThat(count("market_analysis_publication")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT payload_json FROM market_analysis_publication WHERE id=?", String.class, publication.id())).isEqualTo("{}");
    }
    @Test void cursorPagesAreStableAndAllowOlderRecordsWithoutDuplicates() throws Exception {
        var first = store.save(draft(at, null, List.of(), List.of()));
        Instant next = at.plusSeconds(300); when(clock.instant()).thenReturn(next);
        var second = store.save(draft(next, null, List.of(), List.of()));
        assertThat(store.publications(1)).containsExactly(second);
        assertThat(store.publications(1, second.id())).containsExactly(first);
        assertThat(store.publications(1, first.id())).isEmpty();
        mvc.perform(get("/api/v1/market/history/publications?limit=1&before=" + second.id()).with(user("viewer")))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(first.id()));
        mvc.perform(get("/api/v1/market/history/publications?before=not-a-uuid").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/publications?before=00000000-0000-0000-0000-000000000000").with(user("viewer")))
                .andExpect(status().isNotFound());
    }
    @Test void cursorTiesUseTheSameIdOrderAsTheFirstPage() {
        var original = draft(at, null, List.of(), List.of());
        store.save(original);
        store.save(new Draft(original.regime(), original.dynamics(), List.of(), List.of(), List.of(), Map.of("newSetting", "true"), List.of()));
        var ordered = store.publications(10);
        assertThat(ordered).hasSize(2);
        assertThat(ordered.get(0).id()).isLessThan(ordered.get(1).id());
        assertThat(store.publications(10, ordered.get(0).id())).containsExactly(ordered.get(1));
    }
    private DerivativesSnapshot derivativeSource() {
        Instant received = at.minusSeconds(1);
        var schedule = new FundingSchedule("BYBIT", "BTCUSDT", 480, "official-test-metadata", received,
                at.minusSeconds(86400), at.minusSeconds(86400), at.plusSeconds(86400));
        return new DerivativesSnapshot("BYBIT", received, "https://example.test/bybit",
                List.of(new DerivativesSnapshot.Point(at.minusSeconds(3600), new BigDecimal("0.0001234567890123456789"))),
                List.of(new DerivativesSnapshot.Point(at.minusSeconds(300), new BigDecimal("10000"))),
                List.of(new DerivativesSnapshot.Point(at.minusSeconds(300), new BigDecimal("50000"))), "BTC",
                List.of(schedule), "READY");
    }
    private Draft derivativesDraft(DerivativesSnapshot source) {
        var base = draft(at, null, List.of(), List.of());
        var derivatives = new DerivativesEngine().analyze(Map.of("BYBIT",
                new DerivativesEngine.Observation(true, source, source.receivedAt(), null)), at, Duration.ofMinutes(3));
        var context = new CompositeRegimeEngine().analyze(new Inputs(at, base.regime().market(), base.regime().inputs().trend(),
                derivatives, base.regime().inputs().environment(), false));
        return new Draft(context, base.dynamics(), List.of(), List.of(), List.of(), base.settings(), List.of(), Map.of("BYBIT", source));
    }
    @Test void fundingScheduleCoverageAndRawSnapshotAreFrozenInFull() {
        var source = derivativeSource(); history.saveDerivatives(source, source.receivedAt());
        var result = store.save(derivativesDraft(source));
        var payload = store.publication(result.id()).orElseThrow();
        var retained = payload.path("inputs").path("derivativesSnapshots").path("BYBIT");
        assertThat(retained.path("fundingSchedules").get(0).path("effectiveUntil").asString()).isEqualTo(at.plusSeconds(86400).toString());
        assertThat(retained.path("funding").get(0).path("value").decimalValue()).isEqualByComparingTo("0.0001234567890123456789");
        assertThat(payload.path("ruleVersions").path("fundingInterval").asString()).isEqualTo("funding-interval-v1.0");
        jdbc.update("UPDATE market_collection_state SET snapshot_json=NULL WHERE collector='BYBIT'");
        assertThat(store.publication(result.id()).orElseThrow()).isEqualTo(payload);
    }
    @Test void missingOrDifferentRetainedDerivativeSourceCannotBeCertified() {
        var source = derivativeSource(); history.saveDerivatives(source, source.receivedAt());
        var input = derivativesDraft(source);
        assertThatThrownBy(() -> store.save(new Draft(input.regime(), input.dynamics(), List.of(), List.of(), List.of(), input.settings(), List.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("exact retained derivatives");
        emptyPublicationsAndSnapshots();
        var conflicting = new DerivativesSnapshot(source.provider(), source.receivedAt(), source.source(),
                List.of(new DerivativesSnapshot.Point(source.funding().getFirst().at(), BigDecimal.ONE)),
                source.openInterestBtc(), source.pricesUsdt(), source.openInterestBasis(), source.fundingSchedules(), source.fundingMetadataStatus());
        assertThatThrownBy(() -> store.save(new Draft(input.regime(), input.dynamics(), List.of(), List.of(), List.of(), input.settings(), List.of(), Map.of("BYBIT", conflicting))))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("disagrees");
        emptyPublicationsAndSnapshots();
    }
    @Test void fullVixCsvRemainsReferencedWithoutCopyingNineThousandUnusedVersions() {
        var points = new java.util.ArrayList<EnvironmentSnapshot.Point>();
        for (int index = 0; index < 9000; index++) {
            Instant end = at.minus(Duration.ofDays(9000L - index));
            points.add(new EnvironmentSnapshot.Point(end.minus(Duration.ofDays(1)), end,
                    new BigDecimal("20").add(new BigDecimal("0.0001").multiply(BigDecimal.valueOf(index)))));
        }
        var source = new EnvironmentSnapshot("FRED_VIX", at.minusSeconds(1), Map.of("VIX", points),
                "CBOE", "https://example.test/vix-full-csv", List.of());
        history.saveEnvironment(source, source.receivedAt());
        var inspected = history.observations("VIX", "CBOE", "US_MACRO", at.minus(Duration.ofDays(45)), at, at, 100);
        assertThat(inspected).hasSize(45);
        var publication = store.save(draft(at, source, inspected.stream().map(MarketHistoryStore.ObservationVersion::id).toList(), List.of()));
        var payload = store.publication(publication.id()).orElseThrow();
        assertThat(count("market_observation_version")).isEqualTo(9000);
        assertThat(count("market_collection_observation")).isEqualTo(9000);
        assertThat(count("market_analysis_publication_collection")).isEqualTo(1);
        assertThat(count("market_analysis_publication_observation")).isEqualTo(45);
        assertThat(payload.path("inputs").path("observationVersions").size()).isEqualTo(45);
        assertThat(payload.path("inputs").path("observationVersionIds").size()).isEqualTo(45);
        assertThat(payload.path("ruleVersions").path("publicationInputs").asString()).isEqualTo("captured-evidence-v1");
        assertThat(publication.payloadBytes()).isLessThan(256 * 1024);
        assertThat(payload.path("regime")).isEqualTo(json.valueToTree(draft(at, source, List.of(), List.of()).regime()));
    }
    @Test void activityCalculationRetainsItsFourteenInputsAndCurrentMvrvOnly() {
        var points = new java.util.ArrayList<EnvironmentSnapshot.Point>();
        for (int index = 0; index < 20; index++) {
            Instant end = at.minus(Duration.ofDays(20L - index));
            points.add(new EnvironmentSnapshot.Point(end.minus(Duration.ofDays(1)), end, BigDecimal.valueOf(100L + index)));
        }
        // The production parser uses this constructor: display documentation and persisted API source URLs differ.
        var source = new EnvironmentSnapshot("COINMETRICS", at.minusSeconds(1),
                Map.of("ACTIVE_ADDRESSES", points, "TRANSACTIONS", points, "MVRV", points));
        history.saveEnvironment(source, source.receivedAt());
        var base = draft(at, null, List.of(), List.of());
        var env = new EnvironmentEngine().analyze(Map.of("COINMETRICS", new EnvironmentEngine.Observation(true, source,
                source.receivedAt(), null)), at, false);
        var context = new CompositeRegimeEngine().analyze(new Inputs(at, base.regime().market(), base.regime().inputs().trend(),
                base.regime().inputs().derivatives(), env, false));
        var publication = store.save(new Draft(context, base.dynamics(), List.of(), List.of(), List.of(), base.settings(), List.of()));
        assertThat(count("market_collection_observation")).isEqualTo(60);
        assertThat(count("market_analysis_publication_observation")).isEqualTo(29);
        var retained = store.publication(publication.id()).orElseThrow().path("inputs").path("observationVersions");
        var counts = new java.util.HashMap<String, Integer>();
        for (var observation : retained) counts.merge(observation.path("metric").asString(), 1, Integer::sum);
        assertThat(counts).containsEntry("ACTIVE_ADDRESSES", 14).containsEntry("TRANSACTIONS", 14).containsEntry("MVRV", 1);
    }
    @Test void realCryptoSnapshotMatchesItsPersistedApiSourceRatherThanTheDisplayDocumentationUrl() {
        Instant receipt = at.minusSeconds(1);
        var source = new EnvironmentSnapshot("COINGECKO", receipt, Map.of(
                "BTC_DOMINANCE", List.of(new EnvironmentSnapshot.Point(receipt, receipt, new BigDecimal("58.123456"))),
                "ETH_DOMINANCE", List.of(new EnvironmentSnapshot.Point(receipt, receipt, new BigDecimal("11.12"))),
                "MARKET_CAP", List.of(new EnvironmentSnapshot.Point(receipt, receipt, new BigDecimal("2000000000000"))),
                "VOLUME_24H", List.of(new EnvironmentSnapshot.Point(receipt.minus(Duration.ofDays(1)), receipt, new BigDecimal("90000000000")))));
        history.saveEnvironment(source, receipt);
        var base = draft(at, null, List.of(), List.of());
        var env = new EnvironmentEngine().analyze(Map.of("COINGECKO", new EnvironmentEngine.Observation(true, source, receipt, null)), at, false);
        var context = new CompositeRegimeEngine().analyze(new Inputs(at, base.regime().market(), base.regime().inputs().trend(),
                base.regime().inputs().derivatives(), env, false));
        var publication = store.save(new Draft(context, base.dynamics(), List.of(), List.of(), List.of(), base.settings(), List.of()));
        var retained = store.publication(publication.id()).orElseThrow().path("inputs").path("observationVersions");
        assertThat(retained.size()).isEqualTo(4);
        for (var observation : retained) assertThat(observation.path("source").asString()).isEqualTo("https://api.coingecko.com/api/v3/global");
    }
    @Test void currentEnvironmentAnchorMustMatchTheExactStoredSourceValue() {
        var original = vix(at.minusSeconds(1)); history.saveEnvironment(original, original.receivedAt());
        var changed = new EnvironmentSnapshot(original.provider(), original.receivedAt(),
                Map.of("VIX", List.of(new EnvironmentSnapshot.Point(original.series().get("VIX").getFirst().start(),
                        original.series().get("VIX").getFirst().end(), new BigDecimal("99")))),
                original.sourceProvider(), original.sourceUrl(), List.of());
        assertThatThrownBy(() -> store.save(draft(at, changed, List.of(), List.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Environment current input disagrees");
        emptyPublicationsAndSnapshots();
        assertThat(count("market_collection_observation")).isEqualTo(1);
    }
    @Test void conflictingSourcesInsideOneRunAreRejectedEvenWhenPeriodAndValueMatch() {
        var source = vix(at.minusSeconds(1)); history.saveEnvironment(source, source.receivedAt());
        var original = source.series().get("VIX").getFirst();
        String other = history.savePoint(new HistoryObservation("CBOE", "VIX", "US_MACRO", "index", "environment-observation-v1", "daily",
                "https://example.test/different-origin", original.start(), original.end(), original.value(), source.receivedAt()));
        String run = jdbc.queryForObject("SELECT id FROM market_collection_run WHERE collector='FRED_VIX'", String.class);
        jdbc.update("INSERT INTO market_collection_observation VALUES (?,?)", run, other);
        assertThatThrownBy(() -> store.save(draft(at, source, List.of(), List.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("conflicting source definitions");
        emptyPublicationsAndSnapshots();
        assertThat(count("market_collection_observation")).isEqualTo(2);
    }
    @Test void unavailableOlderSourceMemberIsStillRejectedEvenWhenNotCopiedToPayload() {
        var newest = vix(at.minusSeconds(1)).series().get("VIX").getFirst();
        var old = new EnvironmentSnapshot.Point(at.minus(Duration.ofDays(900)), at.minus(Duration.ofDays(899)), BigDecimal.ONE);
        var source = new EnvironmentSnapshot("FRED_VIX", at.minusSeconds(1), Map.of("VIX", List.of(old, newest)),
                "CBOE", "https://example.test/vix", List.of());
        history.saveEnvironment(source, source.receivedAt());
        jdbc.update("UPDATE market_observation_version SET published_at=? WHERE period_end=?",
                MarketHistoryStore.ts(at.plusSeconds(1)), MarketHistoryStore.ts(old.end()));
        assertThatThrownBy(() -> store.save(draft(at, source, List.of(), List.of())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("received later than its source");
        emptyPublicationsAndSnapshots();
    }
    private void replaceHistoricalFixture(String id, String payload) throws Exception {
        byte[] bytes = payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        String hash = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        jdbc.update("UPDATE market_analysis_publication SET payload_json=?,payload_sha256=?,payload_bytes=? WHERE id=?", payload, hash, bytes.length, id);
    }
}
