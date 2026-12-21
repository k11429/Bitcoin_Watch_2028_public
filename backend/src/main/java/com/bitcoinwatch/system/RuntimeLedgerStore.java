package com.bitcoinwatch.system;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class RuntimeLedgerStore {
    static final String APPLICATION_NAME = "BTC_WATCH_API";
    private final JdbcTemplate jdbc;

    public RuntimeLedgerStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional
    public void open(String id, Instant startedAt) {
        int existing = jdbc.queryForObject("SELECT count(*) FROM application_runtime_session WHERE id=?", Integer.class, id);
        if (existing == 0) jdbc.update("""
                INSERT INTO application_runtime_session
                  (id,application_name,started_at,last_heartbeat_at,state)
                VALUES (?,?,?,?, 'STARTING')
                """, id, APPLICATION_NAME, ts(startedAt), ts(startedAt));
        jdbc.update("""
                UPDATE application_runtime_session
                   SET state='INTERRUPTION_UNCONFIRMED',
                       interruption_detected_at=CASE WHEN last_heartbeat_at>? THEN last_heartbeat_at ELSE ? END,
                       interrupted_by_session_id=?
                 WHERE application_name=? AND id<>? AND state IN ('STARTING','READY')
                """, ts(startedAt), ts(startedAt), id, APPLICATION_NAME, id);
    }

    public void ready(String id, Instant at) {
        jdbc.update("""
                UPDATE application_runtime_session
                   SET state='READY', ready_at=COALESCE(ready_at,?),
                       last_heartbeat_at=CASE WHEN last_heartbeat_at>? THEN last_heartbeat_at ELSE ? END
                 WHERE id=? AND application_name=? AND state IN ('STARTING','READY')
                """, ts(at), ts(at), ts(at), id, APPLICATION_NAME);
    }

    public void heartbeat(String id, Instant at) {
        jdbc.update("""
                UPDATE application_runtime_session
                   SET last_heartbeat_at=CASE WHEN last_heartbeat_at>? THEN last_heartbeat_at ELSE ? END
                 WHERE id=? AND application_name=? AND state IN ('STARTING','READY')
                """, ts(at), ts(at), id, APPLICATION_NAME);
    }

    public void stop(String id, Instant at, boolean wasReady) {
        jdbc.update("""
                UPDATE application_runtime_session
                   SET state=?, stopped_at=CASE WHEN last_heartbeat_at>? THEN last_heartbeat_at ELSE ? END,
                       last_heartbeat_at=CASE WHEN last_heartbeat_at>? THEN last_heartbeat_at ELSE ? END
                 WHERE id=? AND application_name=? AND state IN ('STARTING','READY')
                """, wasReady ? "STOPPED_GRACEFULLY" : "STARTUP_FAILED",
                ts(at), ts(at), ts(at), ts(at), id, APPLICATION_NAME);
    }

    private static Timestamp ts(Instant value) { return Timestamp.from(value); }
}
