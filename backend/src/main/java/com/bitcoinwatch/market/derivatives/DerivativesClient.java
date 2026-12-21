package com.bitcoinwatch.market.derivatives;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

@Component
public class DerivativesClient {
    private static final int FUNDING_PAGE_LIMIT = 200;
    private static final int FUNDING_MAX_PAGES = 16;
    private final HttpClient http;
    private final DerivativesProperties properties;
    private final DerivativesPayloadMapper mapper;
    private final Clock clock;
    public DerivativesClient(HttpClient marketDataHttpClient, DerivativesProperties properties,
            DerivativesPayloadMapper mapper, Clock marketDataClock) {
        this.http = marketDataHttpClient; this.properties = properties; this.mapper = mapper; this.clock = marketDataClock;
    }
    public DerivativesSnapshot fetch(String provider) throws IOException, InterruptedException {
        boolean bybit = provider.equals("BYBIT");
        URI base = bybit ? properties.bybitBaseUri() : properties.binanceBaseUri();
        String funding = get(base, bybit ? "/v5/market/funding/history?category=linear&symbol=BTCUSDT&limit=30"
                : "/fapi/v1/fundingRate?symbol=BTCUSDT&limit=30");
        String oi = get(base, bybit ? "/v5/market/open-interest?category=linear&symbol=BTCUSDT&intervalTime=5min&limit=60"
                : "/futures/data/openInterestHist?symbol=BTCUSDT&period=5m&limit=60");
        String prices = get(base, bybit ? "/v5/market/kline?category=linear&symbol=BTCUSDT&interval=5&limit=20"
                : "/fapi/v1/klines?symbol=BTCUSDT&interval=5m&limit=20");
        var snapshot = mapper.parse(provider, funding, oi, prices, clock.instant(), base.toString());
        java.util.List<FundingSchedule> schedules = java.util.List.of();
        String status = "UNAVAILABLE";
        String metadataPath = bybit ? "/v5/market/instruments-info?category=linear&symbol=BTCUSDT" : "/fapi/v1/fundingInfo";
        try {
            String metadata = get(base, metadataPath);
            schedules = mapper.fundingSchedules(provider, metadata, clock.instant(), base.resolve(metadataPath).toString());
            if (!schedules.isEmpty()) status = "READY";
        } catch (IOException | RuntimeException unavailable) {
            // Metadata failure must not erase independently valid price/OI or the raw Funding observations.
        }
        return new DerivativesSnapshot(snapshot.provider(), clock.instant(), snapshot.source(), snapshot.funding(),
                snapshot.openInterestBtc(), snapshot.pricesUsdt(), snapshot.openInterestBasis(), schedules, status);
    }
    public DerivativesSnapshot fetchHistory(String provider, java.time.Instant from, java.time.Instant to) throws IOException, InterruptedException {
        if (!java.util.List.of("BYBIT", "BINANCE_FUTURES").contains(provider) || !from.isBefore(to)
                || java.time.Duration.between(from, to).compareTo(java.time.Duration.ofHours(8)) > 0 || to.isAfter(clock.instant()))
            throw new IllegalArgumentException("Invalid recovery range");
        boolean bybit = provider.equals("BYBIT");
        URI base = bybit ? properties.bybitBaseUri() : properties.binanceBaseUri();
        String times = "&startTime=" + from.toEpochMilli() + "&endTime=" + (to.toEpochMilli() - 1);
        String funding = get(base, (bybit ? "/v5/market/funding/history?category=linear&symbol=BTCUSDT&limit=200"
                : "/fapi/v1/fundingRate?symbol=BTCUSDT&limit=200") + times);
        String oi = get(base, (bybit ? "/v5/market/open-interest?category=linear&symbol=BTCUSDT&intervalTime=5min&limit=200"
                : "/futures/data/openInterestHist?symbol=BTCUSDT&period=5m&limit=200") + times);
        String prices = get(base, (bybit ? "/v5/market/kline?category=linear&symbol=BTCUSDT&interval=5&limit=200"
                : "/fapi/v1/klines?symbol=BTCUSDT&interval=5m&limit=200")
                + (bybit ? "&start=" + from.toEpochMilli() + "&end=" + (to.toEpochMilli() - 1) : times));
        var result = mapper.parse(provider, funding, oi, prices, clock.instant(), base.toString());
        if (result.funding().size() >= 200 || result.openInterestBtc().size() >= 200 || result.pricesUsdt().size() >= 200)
            throw new IOException("Recovery response truncated");
        return result;
    }

    /** Fetch past settled Funding only; no OI, price, account or schedule requests. The end is exclusive. */
    public List<DerivativesSnapshot.Point> fetchFundingHistory(String provider, Instant from, Instant to)
            throws IOException, InterruptedException {
        Instant now = clock.instant();
        if (provider == null || !List.of("BINANCE_FUTURES", "BYBIT").contains(provider)
                || from == null || to == null || !from.isBefore(to) || to.isAfter(now)
                || Duration.between(from, to).compareTo(Duration.ofDays(8)) > 0)
            throw new IllegalArgumentException("Invalid Funding history range");
        // Provider timestamps have millisecond precision. Ceil the lower bound; floor the exclusive upper bound.
        long start, end;
        try {
            start = from.toEpochMilli();
            if (from.getNano() % 1_000_000 != 0) start = Math.addExact(start, 1);
            end = to.toEpochMilli();
            if (to.getNano() % 1_000_000 == 0) end = Math.subtractExact(end, 1);
        } catch (ArithmeticException invalid) {
            throw new IllegalArgumentException("Funding history range exceeds provider timestamp bounds", invalid);
        }
        if (start > end) return List.of();
        boolean bybit = provider.equals("BYBIT");
        URI base = bybit ? properties.bybitBaseUri() : properties.binanceBaseUri();
        String endpoint = bybit ? "/v5/market/funding/history?category=linear&symbol=BTCUSDT&limit="
                : "/fapi/v1/fundingRate?symbol=BTCUSDT&limit=";
        var points = new TreeMap<Instant, DerivativesSnapshot.Point>();
        for (int pageIndex = 0; pageIndex < FUNDING_MAX_PAGES; pageIndex++) {
            String payload = get(base, endpoint + FUNDING_PAGE_LIMIT + "&startTime=" + start + "&endTime=" + end);
            DerivativesPayloadMapper.FundingPage page;
            try {
                page = mapper.fundingPage(provider, payload);
            } catch (RuntimeException invalid) {
                throw new IOException("Invalid Funding history response", invalid);
            }
            if (page.rawRowCount() > FUNDING_PAGE_LIMIT) throw new IOException("Funding history page exceeds requested limit");
            for (var point : page.points()) {
                if (point.at().isBefore(from) || !point.at().isBefore(to) || point.at().isAfter(now)) continue;
                var previous = points.putIfAbsent(point.at(), point);
                if (previous != null && previous.value().compareTo(point.value()) != 0)
                    throw new IOException("Conflicting Funding history values at the same timestamp");
            }
            if (pageIndex > 0 && page.rawRowCount() > 0
                    && (page.firstAt().toEpochMilli() < start || page.lastAt().toEpochMilli() > end))
                throw new IOException("Funding history pagination made no reliable progress");
            if (page.rawRowCount() < FUNDING_PAGE_LIMIT) return List.copyOf(points.values());
            // A full page outside its requested window cannot prove that the remaining records were fetched.
            long first = page.firstAt().toEpochMilli(), last = page.lastAt().toEpochMilli();
            if (first < start || last > end)
                throw new IOException("Funding history pagination did not respect the requested cursor");
            if (bybit) {
                if (first == start) return List.copyOf(points.values());
                end = first - 1;
            } else {
                if (last == end) return List.copyOf(points.values());
                start = last + 1;
            }
        }
        throw new IOException("Funding history incomplete after the maximum number of pages");
    }

    String get(URI base, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(base.resolve(path)).timeout(properties.requestTimeout())
                .header("Accept", "application/json").header("User-Agent", "BTC-Watch-2028/0.1").GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("HTTP " + response.statusCode());
        return response.body();
    }
}
