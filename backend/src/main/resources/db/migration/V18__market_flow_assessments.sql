-- Independent research module. Existing observations, scores and accounts are untouched.
CREATE TABLE market_flow_lock (id INTEGER PRIMARY KEY);
INSERT INTO market_flow_lock(id) VALUES (1);
CREATE TABLE etf_flow_revision (
    id VARCHAR(36) PRIMARY KEY,
    trade_date DATE NOT NULL,
    revision INTEGER NOT NULL,
    status VARCHAR(24) NOT NULL,
    net_usd NUMERIC(24,2),
    complete_coverage BOOLEAN NOT NULL,
    published_at TIMESTAMP WITH TIME ZONE,
    available_at TIMESTAMP WITH TIME ZONE NOT NULL,
    source_url VARCHAR(512) NOT NULL,
    coverage_id VARCHAR(80) NOT NULL,
    note VARCHAR(500) NOT NULL,
    recorded_by VARCHAR(100) NOT NULL,
    payload_hash VARCHAR(64) NOT NULL,
    UNIQUE(trade_date, revision),
    CHECK(revision > 0),
    CHECK(status IN ('PENDING','PARTIAL','REPORTED','REVISED','NON_TRADING_DAY')),
    CHECK(status NOT IN ('PENDING','NON_TRADING_DAY') OR net_usd IS NULL),
    CHECK(status NOT IN ('REPORTED','REVISED') OR (net_usd IS NOT NULL AND complete_coverage AND published_at IS NOT NULL))
);
CREATE INDEX etf_flow_available ON etf_flow_revision(available_at, trade_date);
CREATE TABLE market_flow_assessment (
    id VARCHAR(36) PRIMARY KEY,
    slot_at TIMESTAMP WITH TIME ZONE NOT NULL,
    phase VARCHAR(24) NOT NULL,
    assessed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    candle_through TIMESTAMP WITH TIME ZONE,
    rule_version VARCHAR(64) NOT NULL,
    state VARCHAR(64) NOT NULL,
    price_structure VARCHAR(64) NOT NULL,
    input_hash VARCHAR(64) NOT NULL,
    input_json TEXT NOT NULL,
    result_json TEXT NOT NULL,
    UNIQUE(slot_at, phase),
    CHECK(phase IN ('HOURLY_PREVIEW','CLOSED_4H'))
);
CREATE INDEX market_flow_history ON market_flow_assessment(assessed_at);
