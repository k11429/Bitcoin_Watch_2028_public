ALTER TABLE market_candles DROP CONSTRAINT ck_market_candles_timeframe;

ALTER TABLE market_candles ADD CONSTRAINT ck_market_candles_timeframe CHECK (
    timeframe IN (
        'MINUTE_1', 'MINUTE_5', 'MINUTE_15',
        'HOUR_1', 'HOUR_4', 'DAY_1', 'WEEK_1', 'MONTH_1'
    )
);
