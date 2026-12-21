package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.bitcoinwatch.market.derivatives.DerivativesClient;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:oi-comparison-history;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class OiComparisonHistoryTests {
    @Autowired HistoryRecoveryStore recovery;
    @Autowired HistoryRecoveryService service;
    @Autowired MarketHistoryStore history;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    @MockitoBean DerivativesClient derivatives;
    private final Instant now = Instant.parse("2026-09-10T03:00:00Z");
    private final String provider = "BINANCE_FUTURES", source = "https://fapi.binance.com", basis = "BINANCE_REPORTED_BTC";
    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(now);
        jdbc.update("DELETE FROM market_history_recovery_gap");
        jdbc.update("UPDATE market_history_recovery SET cursor_at=NULL,attempted_at=NULL,next_attempt_at=NULL,status='PENDING',failures=0,recovered_points=0");
        for (String table : List.of("market_regime_collection", "market_regime_snapshot", "market_collection_observation", "market_observation_version", "market_collection_run")) jdbc.update("DELETE FROM " + table);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=NULL,last_success_at=NULL,last_status=NULL,snapshot_json=NULL");
    }
    private HistoryRecoveryStore.State state() { return recovery.states().stream().filter(s -> s.collector().equals(provider)).findFirst().orElseThrow(); }
    private Instant target() { return HistoryRecoveryPlan.target(provider, now); }
    private DerivativesSnapshot snapshot(Instant from, Instant to, String quantityBasis, String url) {
        var oi = new ArrayList<Point>(); var price = new ArrayList<Point>();
        for (Instant at = from; at.isBefore(to); at = at.plusSeconds(300)) {
            oi.add(new Point(at, BigDecimal.valueOf(100))); price.add(new Point(at, BigDecimal.valueOf(50000)));
        }
        return new DerivativesSnapshot(provider, now, url, List.of(), oi, price, quantityBasis);
    }
    private void live() { history.saveDerivatives(snapshot(target(), target().plusSeconds(300), basis, source), now); }
    private void caughtUp() {
        jdbc.update("UPDATE market_history_recovery SET cursor_at=?,attempted_at=?,status='SCANNED' WHERE collector=?",
                MarketHistoryStore.ts(target()), MarketHistoryStore.ts(now.minusSeconds(60)), provider);
    }
    @Test void existingInstallationQueuesOldHistoryWithoutRewindingCursorOrChangingLiveState() {
        live(); caughtUp(); var before = history.restore(provider, DerivativesSnapshot.class).orElseThrow();
        int queued = recovery.queueOiComparisonHistory(provider, source);
        assertThat(queued).isBetween(20, 32);
        assertThat(recovery.gaps().getFirst().from()).isEqualTo(OiComparisonHistoryPlan.from(now));
        assertThat(recovery.gaps()).allMatch(g -> g.reason().equals("OI_COMPARISON_BACKFILL") && g.attempts() == 0);
        assertThat(state().cursorAt()).isEqualTo(target());
        assertThat(history.restore(provider, DerivativesSnapshot.class).orElseThrow()).isEqualTo(before);
        assertThat(new HistoryRecoveryStore(jdbc, history, clock).gaps()).hasSize(queued);
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isZero();
    }
    @Test void allEightDaysBeyondFiveHundredRowsPreventRedundantWork() {
        history.saveDerivatives(snapshot(OiComparisonHistoryPlan.from(now), target().plusSeconds(300), basis, source), now);
        caughtUp();
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isZero();
        assertThat(recovery.gaps()).isEmpty();
    }
    @Test void latestInvalidRevisionAndInteriorGapAreNotMaskedByOlderValidData() {
        var from = OiComparisonHistoryPlan.from(now);
        history.saveDerivatives(snapshot(from, target().plusSeconds(300), basis, source), now);
        Instant hole = from.plusSeconds(600);
        history.savePoint(new HistoryObservation(provider, "OPEN_INTEREST_BTC", "BTCUSDT", "BTC", "derivatives-observation-v1",
                basis, source, hole, hole, BigDecimal.ZERO, now));
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isEqualTo(1);
        assertThat(recovery.gaps().getFirst().from()).isEqualTo(hole);
        assertThat(recovery.gaps().getFirst().to()).isEqualTo(hole.plusSeconds(300));
    }
    @Test void otherSourceAndQuantityBasisCannotSatisfyCurrentComparison() {
        var from = OiComparisonHistoryPlan.from(now);
        history.saveDerivatives(snapshot(from, target(), "OTHER_BASIS", source), now);
        history.saveDerivatives(snapshot(from, target(), basis, "https://other.example.test"), now);
        live();
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isGreaterThan(0);
        assertThat(recovery.gaps().getFirst().from()).isEqualTo(from);
    }
    @Test void successfulPagePersistsHistoryClearsOnlyItsGapAndSchedulesNextPagePromptly() {
        live(); caughtUp(); recovery.queueOiComparisonHistory(provider, source);
        var gap = recovery.retry(provider, now); var before = state();
        var points = HistoryBatchMapper.derivatives(snapshot(gap.from(), gap.to(), basis, source));
        recovery.savePage(before, new HistoryRecoveryPlan.Window(gap.from(), gap.to(), null), points, gap);
        assertThat(state().cursorAt()).isEqualTo(before.cursorAt());
        assertThat(state().unresolvedWindows()).isEqualTo(before.unresolvedWindows() - 1);
        assertThat(state().status()).isEqualTo("RECOVERING");
        assertThat(state().nextAttemptAt()).isEqualTo(now.plusSeconds(10));
        assertThat(history.observations("OPEN_INTEREST_BTC", provider, "BTCUSDT", gap.from(), gap.from(), now, 10)).hasSize(1);
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isZero();
    }
    @Test void wrongSeriesResponseRetainsDeferredGapAndDoesNotLoopImmediately() {
        live(); caughtUp(); recovery.queueOiComparisonHistory(provider, source); var gap = recovery.retry(provider, now);
        recovery.savePage(state(), new HistoryRecoveryPlan.Window(gap.from(), gap.to(), null),
                HistoryBatchMapper.derivatives(snapshot(gap.from(), gap.to(), "OTHER_BASIS", source)), gap);
        var retained = recovery.gaps().stream().filter(g -> g.from().equals(gap.from())).findFirst().orElseThrow();
        assertThat(retained.reason()).isEqualTo("OI_COMPARISON_MISSING");
        assertThat(retained.retryAt()).isEqualTo(now.plus(Duration.ofHours(6)));
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isZero();
    }
    @Test void sourceFailureKeepsQueuedRangeAndRestartCanRetryIt() throws Exception {
        live(); caughtUp();
        when(derivatives.fetchHistory(eq(provider), any(), any())).thenThrow(new java.io.IOException("unavailable"));
        assertThatThrownBy(() -> service.recover(state())).isInstanceOf(java.io.IOException.class);
        var gap = recovery.retry(provider, now);
        assertThat(gap).isNotNull(); assertThat(state().cursorAt()).isEqualTo(target());
        var restored = new HistoryRecoveryStore(jdbc, history, clock);
        assertThat(restored.retry(provider, now)).isEqualTo(gap);
        doReturn(snapshot(gap.from(), gap.to(), basis, source)).when(derivatives).fetchHistory(provider, gap.from(), gap.to());
        service.recover(state());
        assertThat(recovery.gaps()).noneMatch(g -> g.id().equals(gap.id()));
    }
    @Test void rollbackKeepsGapAndDoesNotLeaveHalfStoredPage() {
        live(); caughtUp(); recovery.queueOiComparisonHistory(provider, source); var gap = recovery.retry(provider, now);
        var points = new ArrayList<>(HistoryBatchMapper.derivatives(snapshot(gap.from(), gap.to(), basis, source)));
        points.add(new HistoryObservation(provider, "OPEN_INTEREST_BTC", "BTCUSDT", "BTC", "derivatives-observation-v1",
                basis, source, now.plusSeconds(300), now.plusSeconds(300), BigDecimal.ONE, now));
        long count = jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Long.class);
        assertThatThrownBy(() -> recovery.savePage(state(), new HistoryRecoveryPlan.Window(gap.from(), gap.to(), null), points, gap))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version", Long.class)).isEqualTo(count);
        assertThat(recovery.retry(provider, now)).isEqualTo(gap);
    }
    @Test void forwardOutageRecoveryTakesPriorityOverOldComparisonPages() throws Exception {
        live(); caughtUp(); recovery.queueOiComparisonHistory(provider, source);
        Instant from = target().minusSeconds(900);
        jdbc.update("UPDATE market_history_recovery SET cursor_at=? WHERE collector=?", MarketHistoryStore.ts(from), provider);
        when(derivatives.fetchHistory(provider, from, target())).thenReturn(snapshot(from, target(), basis, source));
        service.recover(state());
        verify(derivatives).fetchHistory(provider, from, target());
        assertThat(state().cursorAt()).isEqualTo(target());
        assertThat(state().status()).isEqualTo("RECOVERING");
    }
    @Test void firstForwardCatchupQueuesComparisonWorkWithoutWaitingForAnIdleCycle() throws Exception {
        live(); caughtUp();
        Instant from = target().minusSeconds(900);
        jdbc.update("UPDATE market_history_recovery SET cursor_at=? WHERE collector=?", MarketHistoryStore.ts(from), provider);
        assertThat(recovery.gaps()).isEmpty();
        when(derivatives.fetchHistory(provider, from, target())).thenReturn(snapshot(from, target(), basis, source));
        service.recover(state());
        assertThat(state().cursorAt()).isEqualTo(target());
        assertThat(state().unresolvedWindows()).isGreaterThan(0);
        assertThat(state().status()).isEqualTo("RECOVERING");
        assertThat(state().nextAttemptAt()).isEqualTo(now.plusSeconds(10));
        assertThat(recovery.gaps().getFirst().from()).isEqualTo(OiComparisonHistoryPlan.from(now));
    }
    @Test void absentOrChangedCurrentSourceCannotCreateAssumedHistoryDefinition() {
        assertThat(recovery.queueOiComparisonHistory(provider, source)).isZero();
        live();
        assertThat(recovery.queueOiComparisonHistory(provider, "https://other.example.test")).isZero();
        assertThatThrownBy(() -> recovery.queueOiComparisonHistory("COINMETRICS", source)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void advancingClockStillSchedulesNewlyQueuedWorkForTheNextSweep() throws Exception {
        live(); caughtUp();
        Instant from = target().minusSeconds(900);
        jdbc.update("UPDATE market_history_recovery SET cursor_at=? WHERE collector=?", MarketHistoryStore.ts(from), provider);
        when(derivatives.fetchHistory(provider, from, target())).thenReturn(snapshot(from, target(), basis, source));
        var ticks = new java.util.concurrent.atomic.AtomicLong();
        when(clock.instant()).thenAnswer(invocation -> now.plusMillis(ticks.incrementAndGet()));
        service.recover(state());
        assertThat(state().unresolvedWindows()).isGreaterThan(0);
        assertThat(state().status()).isEqualTo("RECOVERING");
        assertThat(state().nextAttemptAt()).isBefore(now.plusSeconds(30));
    }
}
