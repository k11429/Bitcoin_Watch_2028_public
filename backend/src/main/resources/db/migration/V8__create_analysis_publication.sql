CREATE TABLE market_analysis_publication_state (
    singleton_id INTEGER PRIMARY KEY CHECK (singleton_id = 1)
);
INSERT INTO market_analysis_publication_state (singleton_id) VALUES (1);

CREATE TABLE market_analysis_publication (
    id VARCHAR(36) PRIMARY KEY,
    schema_version VARCHAR(80) NOT NULL,
    kind VARCHAR(40) NOT NULL,
    evaluated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE NOT NULL,
    capture_slot TIMESTAMP WITH TIME ZONE NOT NULL,
    market VARCHAR(40) NOT NULL,
    snapshot_id VARCHAR(36) NOT NULL REFERENCES market_regime_snapshot(id),
    configuration_version VARCHAR(80) NOT NULL,
    rule_version VARCHAR(80) NOT NULL,
    summary_text TEXT NOT NULL,
    quality VARCHAR(40) NOT NULL,
    draft_sha256 VARCHAR(64) NOT NULL,
    payload_sha256 VARCHAR(64) NOT NULL,
    payload_bytes INTEGER NOT NULL CHECK (payload_bytes > 0 AND payload_bytes <= 2097152),
    payload_json TEXT NOT NULL,
    UNIQUE (kind, market, capture_slot, configuration_version),
    CHECK (evaluated_at <= published_at),
    CHECK (capture_slot <= evaluated_at)
);
CREATE INDEX ix_analysis_publication_evaluated ON market_analysis_publication(evaluated_at DESC, published_at DESC, id);

CREATE TABLE market_analysis_publication_collection (
    publication_id VARCHAR(36) NOT NULL REFERENCES market_analysis_publication(id),
    run_id VARCHAR(36) NOT NULL REFERENCES market_collection_run(id),
    PRIMARY KEY (publication_id, run_id)
);
CREATE TABLE market_analysis_publication_observation (
    publication_id VARCHAR(36) NOT NULL REFERENCES market_analysis_publication(id),
    observation_id VARCHAR(36) NOT NULL REFERENCES market_observation_version(id),
    PRIMARY KEY (publication_id, observation_id)
);
CREATE TABLE market_analysis_publication_candle (
    publication_id VARCHAR(36) NOT NULL REFERENCES market_analysis_publication(id),
    version_id VARCHAR(64) NOT NULL,
    candle_id BIGINT NOT NULL REFERENCES market_candles(id),
    PRIMARY KEY (publication_id, version_id)
);
CREATE TABLE market_analysis_publication_zone_event (
    publication_id VARCHAR(36) NOT NULL REFERENCES market_analysis_publication(id),
    event_id VARCHAR(36) NOT NULL REFERENCES market_zone_event(id),
    PRIMARY KEY (publication_id, event_id)
);
