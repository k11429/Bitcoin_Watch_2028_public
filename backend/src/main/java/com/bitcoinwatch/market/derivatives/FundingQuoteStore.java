package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class FundingQuoteStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public FundingQuoteStore(JdbcTemplate jdbc, Clock marketDataClock) { this.jdbc = jdbc; this.clock = marketDataClock; }
    public record State(FundingQuote quote, Instant attemptedAt, String status) { }
    @Transactional
    public void save(FundingQuote q, Instant attemptedAt, String runId) {
        lock(q.provider());
        var existing = jdbc.query("SELECT * FROM funding_quote WHERE provider=? AND observed_at=?", FundingQuoteStore::read,
                q.provider(), ts(q.observedAt()));
        if (existing.isEmpty()) jdbc.update("INSERT INTO funding_quote VALUES (?,?,?,?,?,?,?)", q.provider(), ts(q.observedAt()),
                ts(q.receivedAt()), q.source(), q.rate().toPlainString(), ts(q.nextFundingAt()), q.intervalMinutes());
        else {
            var old = existing.getFirst();
            if (old.rate().compareTo(q.rate()) != 0 || !old.nextFundingAt().equals(q.nextFundingAt())
                    || !old.source().equals(q.source()) || !java.util.Objects.equals(old.intervalMinutes(), q.intervalMinutes()))
                throw new IllegalArgumentException("Conflicting quote at same source time");
        }
        jdbc.update("UPDATE funding_quote_collection SET attempted_at=?,status='SUCCESS' WHERE provider=?", ts(attemptedAt), q.provider());
        recordRun(runId, q.provider(), attemptedAt, "SUCCESS");
    }
    @Transactional
    public void failure(String provider, Instant attemptedAt, String status, String runId) {
        if (!java.util.List.of("SOURCE_ERROR", "STORAGE_ERROR").contains(status)) throw new IllegalArgumentException("Invalid failure category");
        lock(provider);
        jdbc.update("UPDATE funding_quote_collection SET attempted_at=?,status=? WHERE provider=?", ts(attemptedAt), status, provider);
        recordRun(runId, provider, attemptedAt, status);
    }
    private void recordRun(String id, String provider, Instant attemptedAt, String status) {
        // The same execution ID is reused on the failure path. An ambiguous commit cannot append a second outcome.
        java.util.UUID.fromString(id);
        jdbc.update("INSERT INTO funding_quote_run(id,provider,attempted_at,completed_at,status) VALUES (?,?,?,?,?)",
                id, provider, ts(attemptedAt), ts(clock.instant().truncatedTo(ChronoUnit.MICROS)), status);
    }
    private void lock(String provider) {
        if (jdbc.queryForList("SELECT provider FROM funding_quote_collection WHERE provider=? FOR UPDATE", String.class, provider).size() != 1)
            throw new IllegalArgumentException("Invalid provider");
    }
    public State restore(String provider, Instant asOf) {
        var quote = before(provider, asOf, asOf).orElse(null);
        return jdbc.query("SELECT attempted_at,status FROM funding_quote_collection WHERE provider=?", (r, i) ->
                new State(quote, r.getTimestamp(1) == null ? null : r.getTimestamp(1).toInstant(), r.getString(2)), provider).getFirst();
    }
    public Optional<FundingQuote> before(String provider, Instant target, Instant asOf) {
        return jdbc.query("""
                SELECT * FROM funding_quote WHERE provider=? AND observed_at<=? AND received_at<=?
                ORDER BY observed_at DESC LIMIT 1
                """, FundingQuoteStore::read, provider, ts(target), ts(asOf)).stream().findFirst();
    }
    private static FundingQuote read(ResultSet r, int i) throws SQLException {
        return new FundingQuote(r.getString("provider"), r.getTimestamp("observed_at").toInstant(),
                r.getTimestamp("received_at").toInstant(), r.getString("source"), new BigDecimal(r.getString("rate_text")),
                r.getTimestamp("next_funding_at").toInstant(), r.getObject("interval_minutes", Integer.class));
    }
    private static Timestamp ts(Instant at) { return Timestamp.from(at); }
}
