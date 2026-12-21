package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProviderId;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Reuses the existing candle-group rate limit/cooldown gates; never writes BTC's canonical candle history. */
@Component
public class WatchlistDailyClient {
    private final BinanceCandleRestClient binance;
    private final UpbitCandleRestClient upbit;
    public WatchlistDailyClient(BinanceCandleRestClient binance, UpbitCandleRestClient upbit) { this.binance = binance; this.upbit = upbit; }
    public List<CandleData> fetch(MarketDataProviderId provider, String symbol, Instant at) throws IOException, InterruptedException {
        Instant end = at.truncatedTo(ChronoUnit.DAYS);
        return provider == MarketDataProviderId.UPBIT ? upbit.fetch(symbol, CandleTimeframe.DAY_1, 31, end)
                : binance.fetch(symbol, CandleTimeframe.DAY_1, 31, end.minus(31, ChronoUnit.DAYS), end);
    }
    public List<CandleData> signalBars(MarketDataProviderId provider, String symbol, Instant at) throws IOException, InterruptedException {
        Instant end = CandleTimeframe.HOUR_4.floorOpenTime(at);
        var bars = provider == MarketDataProviderId.UPBIT ? upbit.fetch(symbol, CandleTimeframe.HOUR_4, 200, end)
                : binance.fetch(symbol, CandleTimeframe.HOUR_4, 200, end.minusSeconds(200L * 14400), end);
        // Upbit may return older bars for no-trade gaps. Never substitute these for missing calendar intervals.
        return bars.stream().filter(c -> c.provider() == provider && c.symbol().equals(symbol) && c.timeframe() == CandleTimeframe.HOUR_4
                && c.closed() && !c.closeTime().isAfter(end) && !c.openTime().isBefore(end.minusSeconds(200L * 14400))).toList();
    }

    /** Latest bounded calendar window for both price rules, separate from BTC's canonical history. */
    public List<CandleData> ruleBars(MarketDataProviderId provider, String symbol, CandleTimeframe timeframe, Instant at)
            throws IOException, InterruptedException {
        if (!Set.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1).contains(timeframe))
            throw new IllegalArgumentException("지원하지 않는 규칙 분석 주기예요.");
        Instant end = timeframe.floorOpenTime(at), start = end;
        for (int i = 0; i < 250; i++) start = timeframe.previousOpenTime(start);
        List<CandleData> bars;
        if (provider == MarketDataProviderId.UPBIT) {
            var first = upbit.fetch(symbol, timeframe, 200, end);
            bars = new ArrayList<>(first);
            // Upbit's upper bound is 200 per request. Never page indefinitely or fill no-trade intervals.
            if (first.size() == 200) {
                Instant before = first.stream().map(CandleData::openTime).min(Comparator.naturalOrder()).orElse(end);
                if (before.isBefore(end) && before.isAfter(start)) bars.addAll(upbit.fetch(symbol, timeframe, 50, before));
            }
        } else bars = binance.fetch(symbol, timeframe, 250, start, end);
        Instant windowStart = start;
        return bars.stream().filter(c -> c.provider() == provider && c.symbol().equals(symbol) && c.timeframe() == timeframe
                && c.closed() && !c.closeTime().isAfter(end) && !c.openTime().isBefore(windowStart))
                .sorted(Comparator.comparing(CandleData::openTime)).toList();
    }

    /** One bounded page through the existing shared provider gate. No persistence or gap fabrication. */
    public List<CandleData> backtestPage(MarketDataProviderId provider, String symbol, CandleTimeframe timeframe,
            Instant from, Instant through) throws IOException, InterruptedException {
        if (!Set.of(CandleTimeframe.HOUR_4, CandleTimeframe.DAY_1, CandleTimeframe.WEEK_1).contains(timeframe)
                || from == null || through == null || !from.isBefore(through)
                || !timeframe.floorOpenTime(from).equals(from) || !timeframe.floorOpenTime(through).equals(through)
                || timeframe.intervalsBetween(from, through) > 200)
            throw new IllegalArgumentException("과거 수집 페이지의 주기·범위를 확인해 주세요.");
        int count = (int) timeframe.intervalsBetween(from, through);
        return provider == MarketDataProviderId.UPBIT ? upbit.fetch(symbol, timeframe, count, through)
                : binance.fetch(symbol, timeframe, count, from, through);
    }
}
