package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProviderId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Durable scan watermarks and unresolved coverage; never inferred from MAX(live open_time). */
@Service
public class CandleRecoveryStore {
    public record Key(MarketDataProviderId provider, String symbol, CandleTimeframe timeframe) { }
    public record State(Key key, Instant from, Instant cursor, Instant target, Instant nextAttempt,
                        Instant updatedAt, String status, int failures, long savedPages, String lastError,
                        int unresolvedWindows) { }
    public record Gap(Key key, Instant from, Instant to, int missingCandles, int attempts,
                      Instant retryAt, String reason) { }
    private final JdbcTemplate jdbc;
    public CandleRecoveryStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public Instant cooldown(String provider) {
        return jdbc.query("SELECT blocked_until FROM candle_rest_cooldown WHERE provider=?",
                (r,i) -> at(r,"blocked_until"),provider).stream().findFirst().orElse(null);
    }
    @Transactional
    public void blockRequests(String provider,Instant until) {
        Instant max=Instant.parse("9999-12-31T00:00:00Z");
        if(until.isAfter(max)) until=max;
        int updated=jdbc.update("UPDATE candle_rest_cooldown SET blocked_until=GREATEST(blocked_until,?) WHERE provider=?",ts(until),provider);
        if(updated==0) jdbc.update("INSERT INTO candle_rest_cooldown (provider,blocked_until) VALUES (?,?)",provider,ts(until));
    }
    private static Timestamp ts(Instant time) { return Timestamp.from(time); }
    private static Key key(java.sql.ResultSet r) throws java.sql.SQLException {
        return new Key(MarketDataProviderId.valueOf(r.getString("provider")), r.getString("symbol"),
                CandleTimeframe.valueOf(r.getString("timeframe")));
    }
    private static Instant at(java.sql.ResultSet r, String column) throws java.sql.SQLException {
        return r.getTimestamp(column).toInstant();
    }
    public List<State> states() {
        return jdbc.query("""
                SELECT r.*, (SELECT COUNT(*) FROM candle_history_recovery_gap g
                  WHERE g.provider=r.provider AND g.symbol=r.symbol AND g.timeframe=r.timeframe) AS gaps
                FROM candle_history_recovery r ORDER BY provider,symbol,timeframe
                """, (r, i) -> new State(key(r), at(r,"from_at"), at(r,"cursor_at"), at(r,"target_at"),
                at(r,"next_attempt_at"), at(r,"updated_at"), r.getString("status"), r.getInt("failures"),
                r.getLong("saved_pages"), r.getString("last_error"), r.getInt("gaps")));
    }
    public State state(Key key) { return states().stream().filter(s -> s.key().equals(key)).findFirst().orElse(null); }
    public List<Gap> gaps() {
        return jdbc.query("SELECT * FROM candle_history_recovery_gap ORDER BY retry_at LIMIT 100", (r,i) -> gap(r));
    }
    private static Gap gap(java.sql.ResultSet r) throws java.sql.SQLException {
        return new Gap(key(r), at(r,"from_at"), at(r,"to_at"), r.getInt("missing_candles"),
                r.getInt("attempts"), at(r,"retry_at"), r.getString("reason"));
    }
    public Gap dueGap(Key k, Instant now) {
        return jdbc.query("""
                SELECT * FROM candle_history_recovery_gap WHERE provider=? AND symbol=? AND timeframe=?
                  AND retry_at<=? ORDER BY retry_at LIMIT 1
                """, (r,i) -> gap(r), k.provider().name(), k.symbol(), k.timeframe().name(), ts(now))
                .stream().findFirst().orElse(null);
    }
    @Transactional
    public State initialize(Key k, Instant target, int bootstrapBars, Instant now) {
        State existing = state(k);
        if (existing != null) return existing;
        Instant seed = target;
        for (int i=0; i<bootstrapBars; i++) seed = k.timeframe().previousOpenTime(seed);
        // First upgrade also scans holes already hidden behind the recent backfill window.
        Timestamp oldest = jdbc.queryForObject("SELECT MIN(open_time) FROM market_candles WHERE provider=? AND symbol=? AND timeframe=?",
                Timestamp.class, k.provider().name(), k.symbol(), k.timeframe().name());
        if (oldest != null) seed = k.timeframe().floorOpenTime(oldest.toInstant());
        jdbc.update("""
                INSERT INTO candle_history_recovery
                  (provider,symbol,timeframe,from_at,cursor_at,target_at,next_attempt_at,updated_at,status)
                VALUES (?,?,?,?,?,?,?,?, 'RECOVERING')
                """, k.provider().name(), k.symbol(), k.timeframe().name(), ts(seed), ts(seed), ts(target), ts(now), ts(now));
        return state(k);
    }
    public int missing(Key k, Instant from, Instant to) {
        var stored = new HashSet<>(jdbc.query("""
                SELECT open_time FROM market_candles WHERE provider=? AND symbol=? AND timeframe=?
                  AND open_time>=? AND open_time<? AND closed=true
                  AND (provider<>'UPBIT' OR source='REST')
                """, (r,i) -> at(r,"open_time"), k.provider().name(), k.symbol(), k.timeframe().name(), ts(from), ts(to)));
        int missing = 0;
        for (Instant open=from; open.isBefore(to); open=k.timeframe().nextOpenTime(open))
            if (!stored.contains(open)) missing++;
        return missing;
    }
    /** Candles have committed first. Failure here replays the page safely on the next attempt. */
    @Transactional
    public void saved(State s, Instant from, Instant to, Instant target, Gap retry, Instant now) {
        Key k = s.key();
        if (!from.isBefore(to) || to.isAfter(target) || target.isAfter(now)
                || !from.equals(k.timeframe().floorOpenTime(from)) || !to.equals(k.timeframe().floorOpenTime(to))
                || k.timeframe().intervalsBetween(from,to)>CandleHistoryRecovery.PAGE_BARS
                || (retry==null && !from.equals(s.cursor()))
                || (retry!=null && (!retry.key().equals(k) || !retry.from().equals(from) || !retry.to().equals(to))))
            throw new IllegalArgumentException("Invalid recovery checkpoint range");
        var cursor = jdbc.queryForObject("""
                SELECT cursor_at FROM candle_history_recovery WHERE provider=? AND symbol=? AND timeframe=? FOR UPDATE
                """, Timestamp.class, k.provider().name(), k.symbol(), k.timeframe().name()).toInstant();
        if (!cursor.equals(s.cursor())) throw new IllegalStateException("Recovery cursor changed during page");
        int missing = missing(k, from, to);
        jdbc.update("DELETE FROM candle_history_recovery_gap WHERE provider=? AND symbol=? AND timeframe=? AND from_at=? AND to_at=?",
                k.provider().name(), k.symbol(), k.timeframe().name(), ts(from), ts(to));
        if (missing > 0) jdbc.update("""
                INSERT INTO candle_history_recovery_gap
                  (provider,symbol,timeframe,from_at,to_at,missing_candles,attempts,retry_at,reason)
                VALUES (?,?,?,?,?,?,?,?,?)
                """, k.provider().name(), k.symbol(), k.timeframe().name(), ts(from), ts(to), missing,
                retry == null ? 1 : retry.attempts()+1, ts(now.plusSeconds(21600)), "SOURCE_ABSENT_OR_UNCONFIRMED");
        Instant nextCursor = retry == null ? to : cursor;
        int gaps = state(k).unresolvedWindows();
        jdbc.update("""
                UPDATE candle_history_recovery SET cursor_at=?,target_at=?,next_attempt_at=?,updated_at=?,status=?,
                  failures=0,last_error=NULL,saved_pages=saved_pages+1 WHERE provider=? AND symbol=? AND timeframe=?
                """, ts(nextCursor), ts(target), ts(now.plusSeconds(5)), ts(now), status(nextCursor,target,gaps),
                k.provider().name(), k.symbol(), k.timeframe().name());
    }
    public void idle(State s, Instant target, Instant now) {
        Key k=s.key();
        jdbc.update("""
                UPDATE candle_history_recovery SET target_at=?,status=?,updated_at=?,next_attempt_at=?
                WHERE provider=? AND symbol=? AND timeframe=?
                """, ts(target), status(s.cursor(),target,s.unresolvedWindows()), ts(now), ts(now.plusSeconds(5)),
                k.provider().name(), k.symbol(), k.timeframe().name());
    }
    public void failed(State s, String category, Instant retryAt, Instant now) {
        Key k=s.key();
        jdbc.update("""
                UPDATE candle_history_recovery SET status='RETRY_WAIT',failures=failures+1,last_error=?,next_attempt_at=?,updated_at=?
                WHERE provider=? AND symbol=? AND timeframe=?
                """, category, ts(retryAt), ts(now), k.provider().name(), k.symbol(), k.timeframe().name());
    }
    private static String status(Instant cursor, Instant target, int gaps) {
        return cursor.isBefore(target) ? "RECOVERING" : gaps>0 ? "PARTIAL" : "CAUGHT_UP";
    }
}
