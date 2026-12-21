-- Scan position is independent of the newest live candle. It survives application downtime.
CREATE TABLE candle_history_recovery (
    provider VARCHAR(30) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    timeframe VARCHAR(20) NOT NULL,
    from_at TIMESTAMP WITH TIME ZONE NOT NULL,
    cursor_at TIMESTAMP WITH TIME ZONE NOT NULL,
    target_at TIMESTAMP WITH TIME ZONE NOT NULL,
    next_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(32) NOT NULL,
    failures INTEGER NOT NULL DEFAULT 0,
    saved_pages BIGINT NOT NULL DEFAULT 0,
    last_error VARCHAR(100),
    PRIMARY KEY (provider, symbol, timeframe),
    CHECK (from_at <= cursor_at)
);

CREATE TABLE candle_history_recovery_gap (
    provider VARCHAR(30) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    timeframe VARCHAR(20) NOT NULL,
    from_at TIMESTAMP WITH TIME ZONE NOT NULL,
    to_at TIMESTAMP WITH TIME ZONE NOT NULL,
    missing_candles INTEGER NOT NULL,
    attempts INTEGER NOT NULL,
    retry_at TIMESTAMP WITH TIME ZONE NOT NULL,
    reason VARCHAR(80) NOT NULL,
    PRIMARY KEY (provider, symbol, timeframe, from_at, to_at),
    FOREIGN KEY (provider, symbol, timeframe) REFERENCES candle_history_recovery(provider, symbol, timeframe),
    CHECK (from_at < to_at),
    CHECK (missing_candles > 0)
);
CREATE INDEX ix_candle_recovery_gap_retry ON candle_history_recovery_gap(provider, symbol, timeframe, retry_at);

-- A restart must not clear a candle-group API ban for either recent or historical requests.
CREATE TABLE candle_rest_cooldown (
    provider VARCHAR(30) PRIMARY KEY,
    blocked_until TIMESTAMP WITH TIME ZONE NOT NULL
);
