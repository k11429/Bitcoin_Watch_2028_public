CREATE TABLE personal_watchlist (
    user_id BIGINT NOT NULL REFERENCES users(id),
    provider VARCHAR(24) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    added_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, provider, symbol)
);

-- Membership changes preserve the user's historical universe; no implicit default holdings.
CREATE TABLE watchlist_membership_event (
    id VARCHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    provider VARCHAR(24) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    action VARCHAR(8) NOT NULL CHECK (action IN ('ADD', 'REMOVE')),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_watchlist_membership_user ON watchlist_membership_event(user_id, occurred_at);

-- Latest public comparison cache only, NOT immutable historical/backtest evidence.
CREATE TABLE watchlist_market_cache (
    market_key VARCHAR(60) PRIMARY KEY,
    payload_json TEXT NOT NULL,
    stored_at TIMESTAMP WITH TIME ZONE NOT NULL
);
