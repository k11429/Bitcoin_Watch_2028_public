package com.bitcoinwatch.market.candle;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.candle-data")
public record CandleDataProperties(
        boolean enabled,
        int backfillLimit,
        Duration reconciliationInterval,
        List<CandleTimeframe> timeframes,
        URI binanceRestUri,
        URI upbitRestUri
) {
    public CandleDataProperties {
        if (backfillLimit < 200 || backfillLimit > 1000) {
            throw new IllegalArgumentException("Candle backfillLimit은 200~1000이어야 합니다.");
        }
        if (reconciliationInterval == null || reconciliationInterval.isNegative() || reconciliationInterval.isZero()) {
            throw new IllegalArgumentException("Candle reconciliationInterval은 양수여야 합니다.");
        }
        timeframes = timeframes == null ? List.of() : List.copyOf(timeframes);
        if (timeframes.isEmpty()) {
            throw new IllegalArgumentException("하나 이상의 Candle 타임프레임이 필요합니다.");
        }
    }
}
