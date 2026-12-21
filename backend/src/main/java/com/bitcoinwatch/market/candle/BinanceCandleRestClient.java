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

/** Shared process-local gate for both recent and historical Binance spot candle requests. */
@Component
class BinanceCandleRestClient {
    private final HttpClient http;
    private final CandlePayloadMapper mapper;
    private final CandleDataProperties properties;
    private final MarketDataProperties market;
    private final Clock clock;
    private final CandleRecoveryStore recoveryStore;
    private long previousRequestNanos;
    private Instant blockedUntil = Instant.MIN;
    BinanceCandleRestClient(HttpClient http, CandlePayloadMapper mapper, CandleDataProperties properties,
            MarketDataProperties market, Clock marketDataClock, CandleRecoveryStore recoveryStore) {
        this.http=http; this.mapper=mapper; this.properties=properties; this.market=market; this.clock=marketDataClock;
        this.recoveryStore=recoveryStore;
    }
    synchronized List<CandleData> fetch(String symbol, CandleTimeframe timeframe, int count, Instant from, Instant to)
            throws IOException, InterruptedException {
        if (count<1 || count>1000 || (from==null)!=(to==null) || (from!=null && !from.isBefore(to)))
            throw new IllegalArgumentException("Invalid Binance candle range/count");
        Instant persisted=recoveryStore.cooldown("BINANCE_SPOT");
        if(persisted!=null && persisted.isAfter(blockedUntil)) blockedUntil=persisted;
        if (clock.instant().isBefore(blockedUntil)) throw new RateLimitedException(blockedUntil);
        if (previousRequestNanos!=0) {
            long delay=Duration.ofMillis(150).toNanos()-(System.nanoTime()-previousRequestNanos);
            if (delay>0) Thread.sleep(Duration.ofNanos(delay));
        }
        String query="?symbol="+URLEncoder.encode(symbol,StandardCharsets.UTF_8)+"&interval="+timeframe.binanceCode()+"&limit="+count;
        if (from!=null) query+="&startTime="+from.toEpochMilli()+"&endTime="+(to.toEpochMilli()-1);
        var request=HttpRequest.newBuilder(URI.create(properties.binanceRestUri()+query)).timeout(market.connectTimeout())
                .header("Accept","application/json").header("User-Agent","BTC-Watch-2028/0.1").GET().build();
        previousRequestNanos=System.nanoTime();
        var response=http.send(request,HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode()==429 || response.statusCode()==418) {
            Instant now=clock.instant();
            Instant fallback=now.plusSeconds(response.statusCode()==418 ? 600 : 60);
            Instant retry=fallback;
            String header=response.headers().firstValue("Retry-After").orElse("");
            try {
                long seconds=Long.parseLong(header);
                if(seconds>=0) {
                    try { retry=now.plusSeconds(seconds); }
                    catch (RuntimeException overflow) { retry=Instant.MAX; }
                }
            } catch(NumberFormatException notSeconds) {
                try { retry=ZonedDateTime.parse(header,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(); }
                catch(RuntimeException invalid) { /* Keep conservative fallback. */ }
            }
            blockedUntil=retry.isAfter(fallback)?retry:fallback;
            recoveryStore.blockRequests("BINANCE_SPOT",blockedUntil);
            throw new RateLimitedException(blockedUntil);
        }
        if(response.statusCode()<200 || response.statusCode()>=300)
            throw new IOException("Binance candle REST returned HTTP "+response.statusCode());
        var candles=mapper.parseBinanceRest(response.body(),symbol,timeframe);
        if(candles.size()>count) throw new IOException("Binance candle page exceeds requested count");
        return candles;
    }
    static final class RateLimitedException extends IOException {
        final Instant retryAt;
        RateLimitedException(Instant retryAt) { super("Binance candle requests are cooling down"); this.retryAt=retryAt; }
    }
}
