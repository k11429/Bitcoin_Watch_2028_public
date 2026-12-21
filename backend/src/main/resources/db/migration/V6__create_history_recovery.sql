CREATE TABLE market_history_recovery (
    collector VARCHAR(40) PRIMARY KEY REFERENCES market_collection_state(collector),
    cursor_at TIMESTAMP WITH TIME ZONE,
    attempted_at TIMESTAMP WITH TIME ZONE,
    next_attempt_at TIMESTAMP WITH TIME ZONE,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    failures INTEGER NOT NULL DEFAULT 0,
    recovered_points BIGINT NOT NULL DEFAULT 0
);
-- Preserve the pre-restart boundary before live collectors can overwrite last_success_at.
INSERT INTO market_history_recovery (collector, cursor_at)
SELECT collector, last_success_at FROM market_collection_state WHERE collector <> 'COMPOSITE_REGIME';

CREATE TABLE market_history_recovery_gap (
    id VARCHAR(36) PRIMARY KEY,
    collector VARCHAR(40) NOT NULL REFERENCES market_history_recovery(collector),
    from_at TIMESTAMP WITH TIME ZONE NOT NULL,
    to_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reason VARCHAR(40) NOT NULL,
    attempts INTEGER NOT NULL DEFAULT 1,
    retry_at TIMESTAMP WITH TIME ZONE,
    CHECK (from_at < to_at),
    UNIQUE (collector, from_at, to_at)
);
CREATE INDEX idx_recovery_gap_retry ON market_history_recovery_gap(collector, retry_at);
