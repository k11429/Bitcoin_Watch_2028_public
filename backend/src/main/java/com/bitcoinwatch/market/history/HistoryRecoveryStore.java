package com.bitcoinwatch.market.history;

import static com.bitcoinwatch.market.history.MarketHistoryStore.ts;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HistoryRecoveryStore {
    public record State(String collector, Instant cursorAt, Instant attemptedAt, Instant nextAttemptAt,
                        String status, int failures, long recoveredPoints, int unresolvedWindows) { }
    public record Gap(String id, String collector, Instant from, Instant to, String reason, int attempts, Instant retryAt) { }
    private final JdbcTemplate jdbc;
    private final MarketHistoryStore history;
    private final Clock clock;
    public HistoryRecoveryStore(JdbcTemplate jdbc, MarketHistoryStore history, Clock marketDataClock) {
        this.jdbc = jdbc; this.history = history; this.clock = marketDataClock;
    }
    private static Instant at(java.sql.Timestamp t) { return t == null ? null : t.toInstant(); }
    public List<State> states() {
        return jdbc.query("""
                SELECT r.*, (SELECT COUNT(*) FROM market_history_recovery_gap g WHERE g.collector=r.collector) AS gaps
                FROM market_history_recovery r ORDER BY collector
                """, (r, i) -> new State(r.getString("collector"), at(r.getTimestamp("cursor_at")), at(r.getTimestamp("attempted_at")),
                at(r.getTimestamp("next_attempt_at")), r.getString("status"), r.getInt("failures"), r.getLong("recovered_points"), r.getInt("gaps")));
    }
    public List<Gap> gaps() {
        return jdbc.query("SELECT * FROM market_history_recovery_gap ORDER BY from_at LIMIT 100", (r, i) ->
                new Gap(r.getString("id"), r.getString("collector"), at(r.getTimestamp("from_at")), at(r.getTimestamp("to_at")),
                        r.getString("reason"), r.getInt("attempts"), at(r.getTimestamp("retry_at"))));
    }
    public Gap retry(String collector, Instant now) {
        return jdbc.query("SELECT * FROM market_history_recovery_gap WHERE collector=? AND retry_at<=? ORDER BY retry_at LIMIT 1",
                (r, i) -> new Gap(r.getString("id"), collector, at(r.getTimestamp("from_at")), at(r.getTimestamp("to_at")),
                        r.getString("reason"), r.getInt("attempts"), at(r.getTimestamp("retry_at"))), collector, ts(now)).stream().findFirst().orElse(null);
    }
    /** Audit exact OI grid points in the current source/quantity definition, including existing installations. */
    @Transactional
    public int queueOiComparisonHistory(String collector, String source) {
        if (!HistoryRecoveryPlan.derivatives(collector)) throw new IllegalArgumentException("Not an OI collector");
        jdbc.queryForList("SELECT collector FROM market_collection_state WHERE collector=? FOR UPDATE", collector);
        Instant now = clock.instant();
        var snapshot = history.restore(collector, DerivativesSnapshot.class).map(MarketHistoryStore.Restored::snapshot).orElse(null);
        if (snapshot == null || !collector.equals(snapshot.provider()) || !source.equals(snapshot.source())
                || snapshot.receivedAt().isAfter(now) || snapshot.openInterestBtc().isEmpty()) return 0;
        Instant from = OiComparisonHistoryPlan.from(now), to = HistoryRecoveryPlan.target(collector, now);
        // This internal eight-day scan is not the public history API's newest-500 query.
        var observed = new HashSet<Instant>();
        jdbc.query("""
                SELECT o.period_end,o.value_text FROM market_observation_version o
                WHERE o.provider=? AND o.metric='OPEN_INTEREST_BTC' AND o.market='BTCUSDT'
                  AND o.unit='BTC' AND o.definition_version='derivatives-observation-v1' AND o.basis=? AND o.source=?
                  AND o.period_start=o.period_end AND o.period_end>=? AND o.period_end<? AND o.first_received_at<=?
                  AND (o.published_at IS NULL OR o.published_at<=?)
                  AND NOT EXISTS (SELECT 1 FROM market_observation_version n WHERE n.observation_key=o.observation_key
                    AND n.revision>o.revision AND n.first_received_at<=? AND (n.published_at IS NULL OR n.published_at<=?))
                """, r -> {
                    if (new BigDecimal(r.getString("value_text")).signum() > 0) observed.add(at(r.getTimestamp("period_end")));
                }, collector, snapshot.openInterestBasis(), source, ts(from), ts(to), ts(now), ts(now), ts(now), ts(now));
        // All retained gaps, including deferred retries, reserve their ranges. Never bypass a six-hour retry delay.
        var pending = jdbc.query("SELECT from_at,to_at FROM market_history_recovery_gap WHERE collector=? AND from_at<? AND to_at>?",
                (r, i) -> new OiComparisonHistoryPlan.Range(at(r.getTimestamp(1)), at(r.getTimestamp(2))), collector, ts(to), ts(from));
        var missing = OiComparisonHistoryPlan.missing(now, observed, pending);
        for (var range : missing) gap(collector, range.from(), range.to(), "OI_COMPARISON_BACKFILL", 0, now);
        return missing.size();
    }
    /** Lease bounds duplicate work across application instances and expires after a crash. */
    @Transactional
    public boolean claim(State state, Instant now) {
        return jdbc.update("UPDATE market_history_recovery SET next_attempt_at=? WHERE collector=? AND (next_attempt_at IS NULL OR next_attempt_at<=?)",
                ts(now.plusSeconds(300)), state.collector(), ts(now)) == 1;
    }
    @Transactional
    public void savePage(State state, HistoryRecoveryPlan.Window window, List<HistoryObservation> points, Gap retry) {
        savePage(state, window, points, retry, null);
    }
    @Transactional
    public void savePage(State state, HistoryRecoveryPlan.Window window, List<HistoryObservation> points, Gap retry, String comparisonSource) {
        String collector = state.collector();
        // Same lock as live writes, but no live snapshot/status or Regime provenance is changed.
        jdbc.queryForList("SELECT collector FROM market_collection_state WHERE collector=? FOR UPDATE", collector);
        Instant now = clock.instant();
        if (!window.from().isBefore(window.to()) || window.to().isAfter(now)) throw new IllegalArgumentException("Invalid recovery period");
        for (var p : points) {
            Instant pointTime = HistoryRecoveryPlan.derivatives(collector) ? p.end() : p.start();
            if (pointTime.isBefore(window.from()) || !pointTime.isBefore(window.to())) throw new IllegalArgumentException("Observation outside recovery range");
            history.savePoint(p);
        }
        String coverage = HistoryRecoveryPlan.coverage(collector, window, points);
        if (retry != null && retry.reason().startsWith("OI_COMPARISON_")) {
            var snapshot = history.restore(collector, DerivativesSnapshot.class).map(MarketHistoryStore.Restored::snapshot).orElse(null);
            var matching = snapshot == null ? List.<HistoryObservation>of() : points.stream().filter(p ->
                    p.metric().equals("OPEN_INTEREST_BTC") && p.provider().equals(collector) && p.market().equals("BTCUSDT")
                    && p.unit().equals("BTC") && p.definitionVersion().equals("derivatives-observation-v1")
                    && p.basis().equals(snapshot.openInterestBasis()) && p.source().equals(snapshot.source())
                    && p.start().equals(p.end()) && p.value().signum() > 0).toList();
            var timestamps = matching.stream().map(HistoryObservation::end).collect(java.util.stream.Collectors.toSet());
            for (Instant at = window.from(); at.isBefore(window.to()); at = at.plusSeconds(300)) {
                if (!timestamps.contains(at)) { coverage = "OI_COMPARISON_MISSING"; break; }
            }
            if (!coverage.equals("FETCHED")) coverage = "OI_COMPARISON_MISSING";
        }
        if (retry != null) jdbc.update("DELETE FROM market_history_recovery_gap WHERE id=?", retry.id());
        if (!coverage.equals("FETCHED")) gap(collector, window.from(), window.to(), coverage, retry == null ? 1 : retry.attempts() + 1,
                now.plus(Duration.ofHours(6)));
        if (window.skippedFrom() != null) gap(collector, window.skippedFrom(), window.from(), "OUTSIDE_AUTO_WINDOW", 1, null);
        Instant cursor = retry == null ? window.to() : state.cursorAt();
        // A moving target means a periodic forward collector need never enter recover() with window == null.
        // Audit immediately upon catching up, inside the same page transaction and before choosing its next delay.
        if (comparisonSource != null && HistoryRecoveryPlan.derivatives(collector) && cursor != null
                && !cursor.isBefore(HistoryRecoveryPlan.target(collector, now))) queueOiComparisonHistory(collector, comparisonSource);
        // queueOiComparisonHistory timestamps new gaps during this transaction, after the page's initial clock read.
        // Using that earlier instant would miss immediately-due work and incorrectly choose the 15-minute idle delay.
        Instant completedAt = clock.instant();
        boolean backlog = cursor != null && cursor.isBefore(HistoryRecoveryPlan.target(collector, completedAt)) || retry(collector, completedAt) != null;
        jdbc.update("UPDATE market_history_recovery SET cursor_at=?,attempted_at=?,next_attempt_at=?,status=?,failures=0,recovered_points=recovered_points+? WHERE collector=?",
                ts(cursor), ts(completedAt), ts(completedAt.plusSeconds(backlog ? 10 : HistoryRecoveryPlan.derivatives(collector) ? 900 : 21600)),
                backlog ? "RECOVERING" : "SCANNED", points.size(), collector);
    }
    private void gap(String collector, Instant from, Instant to, String reason, int attempts, Instant retryAt) {
        jdbc.update("INSERT INTO market_history_recovery_gap (id,collector,from_at,to_at,reason,attempts,retry_at) VALUES (?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(), collector, ts(from), ts(to), reason, attempts, ts(retryAt));
    }
    @Transactional
    public void expire(Gap gap) {
        jdbc.update("UPDATE market_history_recovery_gap SET reason='OUTSIDE_AUTO_WINDOW',retry_at=NULL WHERE id=?", gap.id());
    }
    @Transactional
    public void idle(State state, String status) {
        Instant now = clock.instant();
        jdbc.update("UPDATE market_history_recovery SET status=?,next_attempt_at=?,failures=0 WHERE collector=?",
                status, ts(now.plusSeconds(HistoryRecoveryPlan.derivatives(state.collector()) ? 900 : 21600)), state.collector());
    }
    @Transactional
    public void failure(State state) {
        Instant now = clock.instant();
        int failures = Math.min(state.failures() + 1, 20);
        long delay = Math.min(21600L, 60L << Math.min(failures, 9));
        jdbc.update("UPDATE market_history_recovery SET status='RETRY_WAIT',failures=?,next_attempt_at=? WHERE collector=?",
                failures, ts(now.plusSeconds(delay)), state.collector());
    }
}
