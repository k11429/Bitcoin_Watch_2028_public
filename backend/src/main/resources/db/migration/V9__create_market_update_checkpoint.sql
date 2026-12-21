CREATE TABLE market_update_checkpoint (
    user_id BIGINT NOT NULL REFERENCES users(id),
    market VARCHAR(40) NOT NULL,
    last_publication_id VARCHAR(36) NOT NULL REFERENCES market_analysis_publication(id),
    acknowledged_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (user_id, market)
);

CREATE INDEX ix_analysis_publication_market_updates
    ON market_analysis_publication(market, kind, evaluated_at, published_at, id);
