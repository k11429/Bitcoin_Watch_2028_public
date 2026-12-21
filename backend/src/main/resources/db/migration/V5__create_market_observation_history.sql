CREATE TABLE market_collection_state (
    collector VARCHAR(40) PRIMARY KEY,
    last_attempt_at TIMESTAMP WITH TIME ZONE,
    last_success_at TIMESTAMP WITH TIME ZONE,
    last_status VARCHAR(32),
    snapshot_json TEXT
);

INSERT INTO market_collection_state (collector) VALUES
('FRED_VIX'), ('FRED_YIELD'), ('COINGECKO'), ('COINMETRICS'),
('BINANCE_FUTURES'), ('BYBIT'), ('COMPOSITE_REGIME');

CREATE TABLE market_collection_run (
    id VARCHAR(36) PRIMARY KEY,
    collector VARCHAR(40) NOT NULL REFERENCES market_collection_state(collector),
    attempted_at TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE,
    status VARCHAR(32) NOT NULL CHECK (status IN ('SUCCESS', 'SOURCE_ERROR', 'STORAGE_ERROR')),
    observation_count INTEGER NOT NULL CHECK (observation_count >= 0)
);
CREATE INDEX ix_collection_received ON market_collection_run(collector, received_at);

CREATE TABLE market_observation_version (
    id VARCHAR(36) PRIMARY KEY,
    observation_key VARCHAR(64) NOT NULL,
    revision INTEGER NOT NULL CHECK (revision > 0),
    provider VARCHAR(40) NOT NULL,
    metric VARCHAR(40) NOT NULL,
    market VARCHAR(40) NOT NULL,
    unit VARCHAR(30) NOT NULL,
    definition_version VARCHAR(80) NOT NULL,
    basis VARCHAR(100) NOT NULL,
    source VARCHAR(1000) NOT NULL,
    period_start TIMESTAMP WITH TIME ZONE NOT NULL,
    period_end TIMESTAMP WITH TIME ZONE NOT NULL,
    value_text VARCHAR(128) NOT NULL,
    first_received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    UNIQUE(observation_key, revision),
    CHECK(period_start <= period_end),
    CHECK(period_end <= first_received_at)
);
CREATE INDEX ix_observation_history ON market_observation_version(metric, provider, market, period_end, first_received_at);

CREATE TABLE market_collection_observation (
    run_id VARCHAR(36) NOT NULL REFERENCES market_collection_run(id),
    observation_id VARCHAR(36) NOT NULL REFERENCES market_observation_version(id),
    PRIMARY KEY(run_id, observation_id)
);
CREATE INDEX ix_collection_observation_reverse ON market_collection_observation(observation_id);

CREATE TABLE market_regime_snapshot (
    id VARCHAR(36) PRIMARY KEY,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    stored_at TIMESTAMP WITH TIME ZONE NOT NULL,
    market VARCHAR(40) NOT NULL,
    rule_version VARCHAR(80) NOT NULL,
    payload_json TEXT NOT NULL
);
CREATE INDEX ix_regime_evaluated ON market_regime_snapshot(evaluated_at);

CREATE TABLE market_regime_collection (
    snapshot_id VARCHAR(36) NOT NULL REFERENCES market_regime_snapshot(id),
    run_id VARCHAR(36) NOT NULL REFERENCES market_collection_run(id),
    PRIMARY KEY(snapshot_id, run_id)
);
