package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import com.bitcoinwatch.market.environment.EnvironmentClient;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesClient;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:recovery-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class HistoryRecoveryTests {
    @Autowired HistoryRecoveryStore recovery;
    @Autowired HistoryRecoveryService service;
    @Autowired MarketHistoryStore history;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    @MockitoBean EnvironmentClient environment;
    @MockitoBean DerivativesClient derivatives;
    private final Instant now = Instant.parse("2026-09-09T12:00:00Z");
    private final Instant day = Instant.parse("2026-09-01T00:00:00Z");
    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(now);
        jdbc.update("DELETE FROM market_history_recovery_gap");
        jdbc.update("UPDATE market_history_recovery SET cursor_at=NULL,attempted_at=NULL,next_attempt_at=NULL,status='PENDING',failures=0,recovered_points=0");
        for (String table : List.of("market_regime_collection", "market_regime_snapshot", "market_collection_observation", "market_observation_version", "market_collection_run")) jdbc.update("DELETE FROM " + table);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=NULL,last_success_at=NULL,last_status=NULL,snapshot_json=NULL");
    }
    private HistoryRecoveryStore.State state(String collector) { return recovery.states().stream().filter(s -> s.collector().equals(collector)).findFirst().orElseThrow(); }
    private HistoryObservation point(String metric, Instant at) {
        return new HistoryObservation("BINANCE_FUTURES", metric, "BTCUSDT", metric.equals("DERIVATIVE_PRICE") ? "USDT" : "BTC",
                "derivatives-observation-v1", "test-basis", "https://example.test", at, at, BigDecimal.ONE, now);
    }
    private List<HistoryObservation> grid(Instant from, Instant to) {
        var points = new ArrayList<HistoryObservation>();
        for (Instant at = from; at.isBefore(to); at = at.plusSeconds(300)) for (String metric : List.of("OPEN_INTEREST_BTC", "DERIVATIVE_PRICE")) points.add(point(metric, at));
        return points;
    }
    @Test void initialRecoverySeedsAtLeastTwentyFiveHoursAndRespectsEightHourPages() {
        var window = HistoryRecoveryPlan.next("BINANCE_FUTURES", now, true, now);
        assertThat(window.from()).isBeforeOrEqualTo(now.minus(Duration.ofHours(25)));
        assertThat(Duration.between(window.from(), window.to())).isEqualTo(Duration.ofHours(8));
    }
    @Test void restartUsesPersistedCursorInsteadOfLatestLiveCollection() {
        var window = new HistoryRecoveryPlan.Window(day, day.plusSeconds(3600), null);
        recovery.savePage(state("BINANCE_FUTURES"), window, grid(window.from(), window.to()), null);
        jdbc.update("UPDATE market_collection_state SET last_success_at=? WHERE collector='BINANCE_FUTURES'", MarketHistoryStore.ts(now));
        var restored = new HistoryRecoveryStore(jdbc, history, clock).states().stream().filter(s -> s.collector().equals("BINANCE_FUTURES")).findFirst().orElseThrow();
        assertThat(HistoryRecoveryPlan.next(restored.collector(), restored.cursorAt(), restored.attemptedAt() == null, now).from()).isEqualTo(window.to());
    }
    @Test void capRecordsSkippedRangeAndYearBoundaryIsSplit() {
        var window = HistoryRecoveryPlan.next("BINANCE_FUTURES", now.minus(Duration.ofDays(100)), false, now);
        assertThat(window.skippedFrom()).isEqualTo(now.minus(Duration.ofDays(100)));
        assertThat(window.from()).isEqualTo(HistoryRecoveryPlan.floor("BINANCE_FUTURES", now));
        recovery.savePage(state("BINANCE_FUTURES"), window, grid(window.from(), window.to()), null);
        assertThat(recovery.gaps()).anyMatch(g -> g.reason().equals("OUTSIDE_AUTO_WINDOW") && g.retryAt() == null);
        var yearly = HistoryRecoveryPlan.next("FRED_YIELD", Instant.parse("2025-12-28T00:00:00Z"), false, Instant.parse("2026-01-09T00:00:00Z"));
        assertThat(yearly.to()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
    }
    @Test void missingInteriorOiIsNotMarkedCompleteEvenWithBothEndpoints() {
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(900), null);
        var points = grid(w.from(), w.to());
        points.removeIf(p -> p.metric().equals("OPEN_INTEREST_BTC") && p.end().equals(day.plusSeconds(300)));
        recovery.savePage(state("BINANCE_FUTURES"), w, points, null);
        assertThat(state("BINANCE_FUTURES").cursorAt()).isEqualTo(w.to());
        assertThat(state("BINANCE_FUTURES").unresolvedWindows()).isEqualTo(1);
        assertThat(recovery.gaps().getFirst().reason()).isEqualTo("MISSING_OBSERVATIONS");
    }
    @Test void gapRetryFillsHoleWithoutMovingCursorBackwards() {
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(600), null);
        recovery.savePage(state("BINANCE_FUTURES"), w, List.of(), null);
        var gap = recovery.gaps().getFirst();
        Instant cursor = state("BINANCE_FUTURES").cursorAt();
        recovery.savePage(state("BINANCE_FUTURES"), w, grid(w.from(), w.to()), gap);
        assertThat(recovery.gaps()).isEmpty();
        assertThat(state("BINANCE_FUTURES").cursorAt()).isEqualTo(cursor);
    }
    @Test void failedPageDoesNotAdvanceCursorAndRetryDelayGrows() {
        var first = state("COINMETRICS"); recovery.failure(first);
        var second = state("COINMETRICS");
        assertThat(second.cursorAt()).isNull(); assertThat(second.attemptedAt()).isNull();
        assertThat(second.nextAttemptAt()).isAfter(now);
        recovery.failure(second);
        assertThat(state("COINMETRICS").nextAttemptAt()).isAfter(second.nextAttemptAt());
    }
    @Test void transactionalRollbackPreservesBothObservationsAndCheckpoint() {
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(600), null);
        assertThatThrownBy(() -> recovery.savePage(state("BINANCE_FUTURES"), w,
                List.of(point("OPEN_INTEREST_BTC", day), point("DERIVATIVE_PRICE", now.plusSeconds(60))), null)).isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Integer.class)).isZero();
        assertThat(state("BINANCE_FUTURES").cursorAt()).isNull();
    }
    @Test void recoveryDoesNotReplaceLiveSnapshotAndReceiptIsNotBackdated() {
        var live = new EnvironmentSnapshot("FRED_VIX", now, Map.of("VIX", List.of(new EnvironmentSnapshot.Point(now.minusSeconds(86400), now, new BigDecimal("20")))), "CBOE", "https://example.test", List.of());
        history.saveEnvironment(live, now);
        var old = new EnvironmentSnapshot("FRED_VIX", now, Map.of("VIX", List.of(new EnvironmentSnapshot.Point(day, day.plusSeconds(86400), new BigDecimal("10")))), "CBOE", "https://example.test", List.of());
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(86400), null);
        recovery.savePage(state("FRED_VIX"), w, HistoryBatchMapper.environment(old), null);
        assertThat(history.restore("FRED_VIX", EnvironmentSnapshot.class).orElseThrow().snapshot()).isEqualTo(live);
        assertThat(history.observations("VIX", "CBOE", "US_MACRO", day, now.minusSeconds(1), now.minusSeconds(1), 10)).isEmpty();
    }
    @Test void retrySamePageReusesObservationVersion() {
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(600), null);
        recovery.savePage(state("BINANCE_FUTURES"), w, grid(w.from(), w.to()), null);
        recovery.savePage(state("BINANCE_FUTURES"), w, grid(w.from(), w.to()), null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Integer.class)).isEqualTo(4);
    }
    @Test void claimPreventsSimultaneousWorkerAndExpiresAfterCrash() {
        var state = state("COINMETRICS");
        assertThat(recovery.claim(state, now)).isTrue();
        assertThat(recovery.claim(state, now)).isFalse();
        assertThat(recovery.claim(state, now.plusSeconds(301))).isTrue();
    }
    @Test void coinGeckoIsExplicitlyUnsupportedWithoutAnyProviderRequest() throws Exception {
        service.recover(state("COINGECKO"));
        assertThat(state("COINGECKO").status()).isEqualTo("UNSUPPORTED");
        verifyNoInteractions(environment, derivatives);
    }
    @Test void sourceFailureDoesNotConsumeWindow() throws Exception {
        when(environment.fetchHistory(eq("COINMETRICS"), any(), any())).thenThrow(new java.io.IOException("unavailable"));
        assertThatThrownBy(() -> service.recover(state("COINMETRICS"))).isInstanceOf(java.io.IOException.class);
        assertThat(state("COINMETRICS").cursorAt()).isNull();
    }
    @Test void dailyNullMetricIsMissingButMacroWeekendIsNotFabricated() {
        var w = new HistoryRecoveryPlan.Window(day, day.plusSeconds(86400), null);
        assertThat(HistoryRecoveryPlan.coverage("COINMETRICS", w, List.of())).isEqualTo("MISSING_OBSERVATIONS");
        assertThat(HistoryRecoveryPlan.coverage("FRED_VIX", w, List.of())).isEqualTo("FETCHED");
        assertThat(HistoryRecoveryPlan.coverage("FRED_VIX", new HistoryRecoveryPlan.Window(day, day.plusSeconds(86400 * 7), null), List.of())).isEqualTo("NO_SOURCE_DATA");
    }
    @Test void statusApiIsAuthenticatedReadOnlyAndHonestAboutCompleteness() throws Exception {
        mvc.perform(get("/api/v1/market/history/recovery")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/recovery").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.collectors.length()").value(6)).andExpect(jsonPath("$.enabled").value(false));
        assertThat(state("COINMETRICS").cursorAt()).isNull();
    }
}
