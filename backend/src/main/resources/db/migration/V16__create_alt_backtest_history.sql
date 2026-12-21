-- Retrospective alt OHLCV is isolated from live BTC candles and the short-window RULES cache.
-- Decimal strings preserve provider precision without a fixed-scale numeric coercion.
CREATE TABLE alt_backtest_candle (
    provider VARCHAR(24) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    timeframe VARCHAR(8) NOT NULL,
    open_time TIMESTAMP WITH TIME ZONE NOT NULL,
    close_time TIMESTAMP WITH TIME ZONE NOT NULL,
    open_price TEXT NOT NULL,
    high_price TEXT NOT NULL,
    low_price TEXT NOT NULL,
    close_price TEXT NOT NULL,
    base_volume TEXT NOT NULL,
    quote_volume TEXT NOT NULL,
    event_at TIMESTAMP WITH TIME ZONE NOT NULL,
    received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    stored_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (provider, symbol, timeframe, open_time),
    CHECK (provider IN ('UPBIT','BINANCE_SPOT')),
    CHECK (timeframe IN ('4h','1d','1w')),
    CHECK (close_time > open_time),
    CHECK (stored_at >= received_at)
);
CREATE INDEX ix_alt_backtest_candle_close ON alt_backtest_candle(provider, symbol, timeframe, close_time);

-- The exact range is part of the key: a different request cannot inherit an unrelated cursor.
-- Successful backward scans cover [cursor_before, range_through); errors never advance the cursor.
CREATE TABLE alt_backtest_history_range (
    provider VARCHAR(24) NOT NULL,
    symbol VARCHAR(30) NOT NULL,
    timeframe VARCHAR(8) NOT NULL,
    range_from TIMESTAMP WITH TIME ZONE NOT NULL,
    range_through TIMESTAMP WITH TIME ZONE NOT NULL,
    cursor_before TIMESTAMP WITH TIME ZONE NOT NULL,
    status VARCHAR(32) NOT NULL,
    fetched_pages INTEGER NOT NULL DEFAULT 0,
    last_error VARCHAR(40),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (provider, symbol, timeframe, range_from, range_through),
    CHECK (provider IN ('UPBIT','BINANCE_SPOT')),
    CHECK (timeframe IN ('4h','1d','1w')),
    CHECK (range_through >= range_from AND cursor_before >= range_from AND cursor_before <= range_through),
    CHECK (fetched_pages >= 0),
    CHECK (status IN ('PENDING','COLLECTING','READY','SOURCE_EXHAUSTED','PAUSED','SOURCE_UNAVAILABLE'))
);
