-- Only executions after this migration are recorded. Never infer old runs from quotes/latest state.
CREATE TABLE funding_quote_run (
    id VARCHAR(36) PRIMARY KEY,
    provider VARCHAR(24) NOT NULL REFERENCES funding_quote_collection(provider),
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(24) NOT NULL,
    CHECK (provider IN ('BINANCE_FUTURES', 'BYBIT')),
    CHECK (status IN ('SUCCESS', 'SOURCE_ERROR', 'STORAGE_ERROR')),
    CHECK (completed_at >= attempted_at)
);
CREATE INDEX funding_quote_run_window_idx ON funding_quote_run(attempted_at, provider);
