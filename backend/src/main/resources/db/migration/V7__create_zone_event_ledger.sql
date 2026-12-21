CREATE TABLE market_zone_event_scope (
    scope_key VARCHAR(100) PRIMARY KEY,
    input_fingerprint VARCHAR(36),
    evaluated_at TIMESTAMP WITH TIME ZONE,
    closed_through TIMESTAMP WITH TIME ZONE,
    received_through TIMESTAMP WITH TIME ZONE
);

INSERT INTO market_zone_event_scope (scope_key) VALUES
('BINANCE_SPOT/BTCUSDT/1m'), ('BINANCE_SPOT/BTCUSDT/5m'),
('BINANCE_SPOT/BTCUSDT/15m'), ('BINANCE_SPOT/BTCUSDT/1h'),
('BINANCE_SPOT/BTCUSDT/4h'), ('BINANCE_SPOT/BTCUSDT/1d'),
('BINANCE_SPOT/BTCUSDT/1w'), ('BINANCE_SPOT/BTCUSDT/1M'),
('UPBIT/KRW-BTC/1m'), ('UPBIT/KRW-BTC/5m'),
('UPBIT/KRW-BTC/15m'), ('UPBIT/KRW-BTC/1h'),
('UPBIT/KRW-BTC/4h'), ('UPBIT/KRW-BTC/1d'),
('UPBIT/KRW-BTC/1w'), ('UPBIT/KRW-BTC/1M');

CREATE TABLE market_zone_event (
    id VARCHAR(36) PRIMARY KEY,
    scope_key VARCHAR(100) NOT NULL REFERENCES market_zone_event_scope(scope_key),
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    first_detected_at TIMESTAMP WITH TIME ZONE NOT NULL,
    event_state VARCHAR(20) NOT NULL,
    payload_json TEXT NOT NULL,
    CONSTRAINT ck_market_zone_event_state CHECK (event_state IN ('BREAK','CONFIRMED','INVALIDATED','EXPIRED'))
);

CREATE INDEX idx_market_zone_event_scope_time ON market_zone_event(scope_key, occurred_at DESC);
