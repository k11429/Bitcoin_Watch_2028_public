package com.bitcoinwatch.market.candle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

@Component
public class CandleGapDetector {

    public List<CandleGap> detect(List<MarketCandle> candles, CandleTimeframe timeframe) {
        if (candles.size() < 2) {
            return List.of();
        }
        List<CandleGap> gaps = new ArrayList<>();
        for (int index = 1; index < candles.size(); index++) {
            Instant expected = timeframe.nextOpenTime(candles.get(index - 1).getOpenTime());
            Instant actual = candles.get(index).getOpenTime();
            if (actual.isAfter(expected)) {
                long count = timeframe.intervalsBetween(expected, actual);
                gaps.add(new CandleGap(expected, timeframe.previousOpenTime(actual), count));
            }
        }
        return List.copyOf(gaps);
    }
}
