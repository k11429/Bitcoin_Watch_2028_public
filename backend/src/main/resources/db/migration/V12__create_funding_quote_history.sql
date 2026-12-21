-- Live, pre-settlement quotes are not settled Funding observations or publication inputs.
CREATE TABLE funding_quote (
    provider VARCHAR(24) NOT NULL,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    source VARCHAR(512) NOT NULL,
    rate_text VARCHAR(128) NOT NULL,
    next_funding_at TIMESTAMP WITH TIME ZONE NOT NULL,
    interval_minutes INTEGER,
    PRIMARY KEY (provider, observed_at),
    CHECK (interval_minutes IS NULL OR interval_minutes BETWEEN 1 AND 1440)
);
CREATE TABLE funding_quote_collection (
    provider VARCHAR(24) PRIMARY KEY,
    attempted_at TIMESTAMP WITH TIME ZONE,
    status VARCHAR(24)
);
INSERT INTO funding_quote_collection(provider) VALUES ('BINANCE_FUTURES'), ('BYBIT');
