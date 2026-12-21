package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.Clock;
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
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.environment.EnvironmentEngine;
import com.bitcoinwatch.market.derivatives.DerivativesEngine;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.analysis.structure.TrendStateEngine;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext.Inputs;
import com.bitcoinwatch.analysis.regime.CompositeRegimeEngine;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:history-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class MarketHistoryTests {
    @Autowired MarketHistoryStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    private final Instant day = Instant.parse("2026-09-01T00:00:00Z");
    private final Instant first = Instant.parse("2026-09-03T00:00:00Z");
    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(first);
        for (String table : List.of("market_regime_collection", "market_regime_snapshot", "market_collection_observation", "market_observation_version", "market_collection_run"))
            jdbc.update("DELETE FROM " + table);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=NULL,last_success_at=NULL,last_status=NULL,snapshot_json=NULL");
    }
    private EnvironmentSnapshot vix(String value, Instant received) {
        return new EnvironmentSnapshot("FRED_VIX", received, Map.of("VIX", List.of(new EnvironmentSnapshot.Point(day, day.plusSeconds(86400), new BigDecimal(value)))),
                "CBOE", "https://example.test/vix", List.of());
    }
    private List<MarketHistoryStore.ObservationVersion> values(Instant at) {
        return store.observations("VIX", "CBOE", "US_MACRO", day, at, at, 100);
    }
    @Test void duplicateValuePreservesFirstReceiptAndExactPrecision() {
        store.saveEnvironment(vix("20.12345678901234567890123456789", first), first);
        when(clock.instant()).thenReturn(first.plusSeconds(60));
        store.saveEnvironment(vix("20.123456789012345678901234567890", first.plusSeconds(60)), first.plusSeconds(60));
        var rows = values(first.plusSeconds(60));
        assertThat(rows).hasSize(1); assertThat(rows.getFirst().revision()).isEqualTo(1);
        assertThat(rows.getFirst().firstReceivedAt()).isEqualTo(first);
        assertThat(rows.getFirst().value()).isEqualByComparingTo("20.12345678901234567890123456789");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_collection_run", Integer.class)).isEqualTo(2);
    }
    @Test void concurrentSameCollectorCannotCreateDuplicateVersions() throws Exception {
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var a = pool.submit(() -> store.saveEnvironment(vix("20", first), first));
            var b = pool.submit(() -> store.saveEnvironment(vix("20", first), first));
            a.get(); b.get();
        }
        assertThat(values(first)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_collection_run", Integer.class)).isEqualTo(2);
    }
    @Test void correctionsAndReversionsAreVersionedAndNeverBackdated() {
        store.saveEnvironment(vix("20", first), first);
        Instant second = first.plusSeconds(60), third = first.plusSeconds(120);
        when(clock.instant()).thenReturn(second); store.saveEnvironment(vix("25", second), second);
        when(clock.instant()).thenReturn(third); store.saveEnvironment(vix("20", third), third);
        assertThat(values(first.minusSeconds(1))).isEmpty();
        assertThat(values(first).getFirst().value()).isEqualByComparingTo("20");
        assertThat(values(second).getFirst().value()).isEqualByComparingTo("25");
        assertThat(values(third).getFirst().revision()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Integer.class)).isEqualTo(3);
    }
    @Test void sourceChangesDoNotJoinSeriesAndFuturePeriodsAreExcluded() {
        store.saveEnvironment(vix("20", first), first);
        var other = new EnvironmentSnapshot("FRED_VIX", first, vix("19", first).series(), "FRED_VIX", "https://example.test/fred", List.of());
        store.saveEnvironment(other, first);
        var future = new EnvironmentSnapshot("FRED_VIX", first, Map.of("VIX", List.of(new EnvironmentSnapshot.Point(first, first.plusSeconds(86400), BigDecimal.TEN))), "CBOE", "https://example.test/vix", List.of());
        store.saveEnvironment(future, first);
        assertThat(values(first)).hasSize(1);
        assertThat(store.observations("VIX", "FRED_VIX", "US_MACRO", day, first, first, 10)).hasSize(1);
    }
    @Test void badObservationRollsBackWholeCollection() {
        var invalid = new EnvironmentSnapshot("FRED_VIX", first, Map.of("VIX", List.of(
                new EnvironmentSnapshot.Point(day, day.plusSeconds(86400), BigDecimal.TEN),
                new EnvironmentSnapshot.Point(day.plusSeconds(5), day, BigDecimal.ONE))), "CBOE", "https://example.test/vix", List.of());
        assertThatThrownBy(() -> store.saveEnvironment(invalid, first)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_collection_run", Integer.class)).isZero();
        assertThat(store.restore("FRED_VIX", EnvironmentSnapshot.class)).isEmpty();
    }
    @Test void freshStoreRestoresSnapshotWithoutAdvancingObservationTimeAndRetainsFailure() {
        var snapshot = vix("20", first); store.saveEnvironment(snapshot, first);
        store.recordFailure("FRED_VIX", first, "SOURCE_ERROR");
        var reopened = new MarketHistoryStore(jdbc, json, clock);
        var saved = reopened.restore("FRED_VIX", EnvironmentSnapshot.class).orElseThrow();
        assertThat(saved.snapshot()).isEqualTo(snapshot); assertThat(saved.status()).isEqualTo("SOURCE_ERROR");
        assertThat(saved.snapshot().receivedAt()).isEqualTo(first);
        assertThat(values(first)).hasSize(1);
    }
    @Test void derivativesKeepSettledRawRateAndBtcQuantity() {
        var s = new DerivativesSnapshot("BYBIT", first, "https://example.test/bybit",
                List.of(new DerivativesSnapshot.Point(day, new BigDecimal("-0.0000123456789"))),
                List.of(new DerivativesSnapshot.Point(day, new BigDecimal("123.456789"))),
                List.of(new DerivativesSnapshot.Point(day, new BigDecimal("50000"))), "BYBIT_BOTH_SIDES_DIVIDED_BY_TWO");
        store.saveDerivatives(s, first);
        var rates = store.observations("FUNDING_RATE", "BYBIT", "BTCUSDT", day, first, first, 10);
        assertThat(rates.getFirst().value()).isEqualByComparingTo("-0.0000123456789");
        assertThat(rates.getFirst().basis()).isEqualTo("settled-rate");
        assertThat(store.restore("BYBIT", DerivativesSnapshot.class).orElseThrow().snapshot()).isEqualTo(s);
    }
    private com.bitcoinwatch.analysis.regime.CompositeRegimeContext regime(EnvironmentSnapshot s) {
        var at = clock.instant();
        var env = new EnvironmentEngine().analyze(Map.of("FRED_VIX", new EnvironmentEngine.Observation(true, s, at, null)), at, false);
        return new CompositeRegimeEngine().analyze(new Inputs(at, "BINANCE_SPOT:BTCUSDT", new TrendStateEngine().analyze(Map.of(), at),
                new DerivativesEngine().analyze(Map.of(), at, java.time.Duration.ofMinutes(3)), env, false));
    }
    @Test void regimeRetainsExactInputsReplayAndLinksWithIdempotentSave() {
        var s = vix("25", first); store.saveEnvironment(s, first);
        when(clock.instant()).thenReturn(first.plusSeconds(1));
        var result = regime(s); store.saveRegime(result); store.saveRegime(result);
        var saved = store.snapshot(result.snapshotId()).orElseThrow();
        assertThat(saved).isEqualTo(result);
        assertThat(new CompositeRegimeEngine().analyze(saved.inputs())).isEqualTo(result);
        assertThat(store.snapshots(10)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_regime_collection", Integer.class)).isEqualTo(1);
        assertThat(saved.inputs().historicalReplayEligible()).isFalse();
    }
    @Test void regimeCannotClaimUnpersistedInputAndRollsBack() {
        var result = regime(vix("25", first));
        assertThatThrownBy(() -> store.saveRegime(result)).isInstanceOf(IllegalStateException.class);
        assertThat(store.snapshots(10)).isEmpty();
    }
    @Test void rangeAndLimitsAreEnforced() {
        assertThatThrownBy(() -> store.observations("VIX", "CBOE", "US_MACRO", day, first, first, 501)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> values(first.plusSeconds(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.observations("VIX", "CBOE", "US_MACRO", day.minusSeconds(400L*86400), first, first, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> store.snapshots(101)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void historyApiIsReadOnlyAuthenticatedAndBounded() throws Exception {
        mvc.perform(get("/api/v1/market/history/status")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/dynamics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/dynamics").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.appliedToRegime").value(false)).andExpect(jsonPath("$.metrics.length()").value(13))
                .andExpect(jsonPath("$.ruleVersion").value("indicator-dynamics-v1.3"))
                .andExpect(jsonPath("$.metrics[0].path.policyVersion").value(IndicatorPathEngine.VERSION));
        mvc.perform(get("/api/v1/market/history/regimes").with(user("viewer"))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/market/history/regimes?limit=101").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/regimes/not-a-uuid").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/regimes/00000000-0000-0000-0000-000000000000").with(user("viewer"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/market/history/status").with(user("viewer"))).andExpect(status().isOk()).andExpect(jsonPath("$.historicalReplayEligible").value(false));
        assertThat(store.snapshots(10)).isEmpty();
    }
    @Test void failedDatabaseCommitCannotBeReportedAsDurable() {
        var failing = mock(MarketHistoryStore.class); doThrow(new IllegalStateException("secret sql")).when(failing).saveEnvironment(any(), any());
        var recorder = new HistoryRecorder(failing);
        assertThatThrownBy(() -> recorder.environment(vix("20", first), first)).isInstanceOf(HistoryRecorder.StorageFailure.class).hasMessageNotContaining("secret");
        assertThat(recorder.storageErrors()).containsEntry("FRED_VIX", "STORAGE_ERROR");
    }
    @Test void fundingMetadataCoverageSurvivesRestartWithoutRewritingItsFirstReceipt() {
        var schedule = new com.bitcoinwatch.market.derivatives.FundingSchedule("BYBIT","BTCUSDT",480,"official-instruments",first,day,null,null);
        var s = new DerivativesSnapshot("BYBIT",first,"test",List.of(),List.of(),List.of(),"BTC",List.of(schedule),"READY");
        store.saveDerivatives(s,first);
        var restored = new MarketHistoryStore(jdbc,json,clock).restore("BYBIT",DerivativesSnapshot.class).orElseThrow().snapshot();
        assertThat(restored.fundingSchedules()).containsExactly(schedule);
        assertThat(restored.fundingSchedules().getFirst().effectiveFrom()).isNull();
        var rows = store.observations("FUNDING_INTERVAL_MINUTES","BYBIT","BTCUSDT",day,first,first,10);
        assertThat(rows).hasSize(1); assertThat(rows.getFirst().start()).isEqualTo(day);
        assertThat(rows.getFirst().end()).isEqualTo(first); assertThat(rows.getFirst().firstReceivedAt()).isEqualTo(first);
        assertThat(rows.getFirst().value()).isEqualByComparingTo("480");
        assertThat(store.observations("FUNDING_INTERVAL_MINUTES","BYBIT","BTCUSDT",day,first.minusSeconds(1),first.minusSeconds(1),10)).isEmpty();
    }
    @Test void laterRecoveryCorrectionCannotMixWithAnOlderCurrentFundingWarning() {
        var rates = new java.util.ArrayList<DerivativesSnapshot.Point>();
        for (int i=0;i<24;i++) rates.add(new DerivativesSnapshot.Point(first.minusSeconds((23L-i)*28800),
                new BigDecimal("0.00017").add(new BigDecimal("0.00001").multiply(BigDecimal.valueOf(i)))));
        var schedule = new com.bitcoinwatch.market.derivatives.FundingSchedule("BYBIT","BTCUSDT",480,"official",first,first,
                rates.getFirst().at(),first);
        var current = new DerivativesSnapshot("BYBIT",first,"test",rates,List.of(),List.of(),"BTC",List.of(schedule),"READY");
        store.saveDerivatives(current,first);
        Instant later = first.plusSeconds(60); when(clock.instant()).thenReturn(later);
        store.savePoint(new HistoryObservation("BYBIT","FUNDING_RATE","BTCUSDT","ratio","derivatives-observation-v1","settled-rate","test",
                first,first,new BigDecimal("-0.0008"),later));
        assertThat(store.observations("FUNDING_RATE","BYBIT","BTCUSDT",first,later,later,10).getFirst().value()).isEqualByComparingTo("-0.0008");
        var derivatives = mock(com.bitcoinwatch.market.derivatives.DerivativesService.class);
        var currentContext = new DerivativesEngine().analyze(Map.of("BYBIT",new DerivativesEngine.Observation(true,current,first,null)),later,java.time.Duration.ofMinutes(3));
        when(derivatives.contextAt(later)).thenReturn(currentContext);
        when(derivatives.snapshotAt("BYBIT",first,later)).thenReturn(java.util.Optional.of(current));
        when(derivatives.snapshotAt(eq("BINANCE_FUTURES"),isNull(),eq(later))).thenReturn(java.util.Optional.empty());
        var environment = mock(com.bitcoinwatch.market.environment.EnvironmentService.class);
        when(environment.contextAt(later)).thenReturn(new EnvironmentEngine().analyze(Map.of(),later,false));
        var report = new IndicatorDynamicsService(store,environment,derivatives,clock).report();
        var funding = report.metrics().stream().filter(m -> m.provider().equals("BYBIT") && m.id().equals("FUNDING_RATE")).findFirst().orElseThrow();
        assertThat(funding.currentQuality()).isEqualTo("READY");
        assertThat(funding.changes().getFirst().status()).isEqualTo("READY");
        assertThat(funding.changes().getFirst().current()).isEqualByComparingTo("0.04");
        assertThat(funding.path().status()).isEqualTo("READY");
        assertThat(funding.path().latestStep()).isPositive();
        when(derivatives.snapshotAt("BYBIT",first,later)).thenReturn(java.util.Optional.empty());
        var raced = new IndicatorDynamicsService(store,environment,derivatives,clock).report().metrics().stream()
                .filter(m -> m.provider().equals("BYBIT") && m.id().equals("FUNDING_RATE")).findFirst().orElseThrow();
        assertThat(raced.changes().getFirst().status()).isNotEqualTo("READY");
        assertThat(raced.path().status()).isNotEqualTo("READY");
    }

    @Test void oldTrendSnapshotKeepsItsTextAndIdWithoutInventingMovementOrRewritingStorage() throws Exception {
        var result = new CompositeRegimeEngine().analyze(new Inputs(first, "BINANCE_SPOT:BTCUSDT",
                new TrendStateEngine().analyze(Map.of(), first),
                new DerivativesEngine().analyze(Map.of(), first, java.time.Duration.ofMinutes(3)),
                new EnvironmentEngine().analyze(Map.of(), first, false), false));
        var root = (tools.jackson.databind.node.ObjectNode) json.valueToTree(result);
        root.put("ruleVersion", "composite-regime-v1.1");
        root.put("summary", "저장 당시 설명 · 변경하지 않음");
        var oldTrend = (tools.jackson.databind.node.ObjectNode) root.path("inputs").path("trend");
        oldTrend.put("ruleVersion", "trend-v2.0");
        oldTrend.put("summary", "과거 추세 설명");
        for (var frame : oldTrend.path("timeframes")) ((tools.jackson.databind.node.ObjectNode) frame).remove("movement");
        String payload = json.writeValueAsString(root);
        jdbc.update("INSERT INTO market_regime_snapshot VALUES (?,?,?,?,?,?)", result.snapshotId(),
                MarketHistoryStore.ts(first), MarketHistoryStore.ts(first), result.market(), "composite-regime-v1.1", payload);

        mvc.perform(get("/api/v1/market/history/regimes/" + result.snapshotId()).with(user("viewer")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshotId").value(result.snapshotId()))
                .andExpect(jsonPath("$.ruleVersion").value("composite-regime-v1.1"))
                .andExpect(jsonPath("$.summary").value("저장 당시 설명 · 변경하지 않음"))
                .andExpect(jsonPath("$.inputs.trend.ruleVersion").value("trend-v2.0"))
                .andExpect(jsonPath("$.inputs.trend.timeframes[0].movement.status").value("LEGACY_UNVERIFIED"))
                .andExpect(jsonPath("$.inputs.trend.timeframes[0].movement.closeChangePercent").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT payload_json FROM market_regime_snapshot WHERE id=?", String.class,
                result.snapshotId())).isEqualTo(payload);
        assertThat(store.snapshots(10)).hasSize(1);
    }
}
