package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.market.MarketDataProperties;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.springframework.stereotype.Component;

/** One gate for this process's Upbit candle-group requests (backfill and close verification). */
@Component
class UpbitCandleRestClient {
    private final HttpClient http;
    private final CandlePayloadMapper mapper;
    private final CandleDataProperties properties;
    private final MarketDataProperties market;
    private final Clock clock;
    private final CandleRecoveryStore recoveryStore;
    private long previousRequestNanos;
    private Instant blockedUntil = Instant.MIN;

    UpbitCandleRestClient(HttpClient http, CandlePayloadMapper mapper, CandleDataProperties properties,
            MarketDataProperties market, Clock marketDataClock, CandleRecoveryStore recoveryStore) {
        this.http = http; this.mapper = mapper; this.properties = properties;
        this.market = market; this.clock = marketDataClock;
        this.recoveryStore = recoveryStore;
    }

    synchronized List<CandleData> fetch(String symbol, CandleTimeframe timeframe, int count, Instant before)
            throws IOException, InterruptedException {
        if (count < 1 || count > 200) throw new IllegalArgumentException("Upbit page count must be 1..200");
        Instant persisted = recoveryStore.cooldown("UPBIT");
        if (persisted != null && persisted.isAfter(blockedUntil)) blockedUntil = persisted;
        if (clock.instant().isBefore(blockedUntil)) throw new RateLimitedException(blockedUntil);
        if (previousRequestNanos != 0) {
            long delay = Duration.ofMillis(150).toNanos() - (System.nanoTime() - previousRequestNanos);
            if (delay > 0) Thread.sleep(Duration.ofNanos(delay));
        }
        String query = "?market=" + encode(symbol) + "&count=" + count
                + (before == null ? "" : "&to=" + encode(before.toString()));
        var request = HttpRequest.newBuilder(URI.create(properties.upbitRestUri() + "/" + timeframe.upbitRestPath() + query))
                .timeout(market.connectTimeout()).header("Accept", "application/json")
                .header("User-Agent", "BTC-Watch-2028/0.1").GET().build();
        Instant requestedAt = clock.instant();
        previousRequestNanos = System.nanoTime();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 429 || response.statusCode() == 418) {
            long fallback = response.statusCode() == 418 ? 600 : 60;
            Instant retry = clock.instant().plusSeconds(fallback);
            String header = response.headers().firstValue("Retry-After").orElse("");
            try {
                long seconds = Long.parseLong(header);
                if (seconds >= 0) {
                    try { retry = clock.instant().plusSeconds(seconds); }
                    catch (java.time.DateTimeException overflow) { retry = Instant.MAX; }
                    catch (ArithmeticException overflow) { retry = Instant.MAX; }
                }
            } catch (NumberFormatException ignored) {
                try { retry = ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(); }
                catch (RuntimeException invalidDate) { /* Keep the conservative fallback. */ }
            }
            blockedUntil = retry.isAfter(clock.instant().plusSeconds(fallback))
                    ? retry : clock.instant().plusSeconds(fallback);
            recoveryStore.blockRequests("UPBIT", blockedUntil);
            throw new RateLimitedException(blockedUntil);
        }
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("Upbit candle REST returned HTTP " + response.statusCode());
        var candles = mapper.parseUpbitRest(response.body(), symbol, timeframe, requestedAt);
        if (candles.size() > count) throw new IOException("Upbit candle page exceeds requested count");
        return candles;
    }

    static final class RateLimitedException extends IOException {
        final Instant retryAt;
        RateLimitedException(Instant retryAt) { super("Upbit candle requests are cooling down"); this.retryAt = retryAt; }
    }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
