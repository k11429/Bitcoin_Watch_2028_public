package com.bitcoinwatch.watchlist;

import com.bitcoinwatch.market.MarketDataProviderId;
import com.bitcoinwatch.market.candle.CandleRecoveryStore;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.List;
import java.util.ArrayList;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Fixed public endpoints only; exchange-listed markets, no credentials, user-provided URL or order API. */
@Component
public class WatchlistMarketClient {
    private final HttpClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final CandleRecoveryStore cooldowns;
    private final Map<MarketDataProviderId, Listings> listings = new HashMap<>();
    private final Map<MarketDataProviderId, Instant> listingRetry = new HashMap<>();
    public WatchlistMarketClient(HttpClient http, ObjectMapper json, Clock marketDataClock, CandleRecoveryStore cooldowns) {
        this.http = http; this.json = json; this.clock = marketDataClock; this.cooldowns = cooldowns;
    }
    public record Quote(BigDecimal price, BigDecimal changePercent, String changeBasis, Instant eventAt, Instant receivedAt, BigDecimal quoteVolume24h) { }
    public record Listings(Set<String> symbols, Instant checkedAt, List<WatchlistCatalog.Market> markets, Set<String> cautions) { }
    public synchronized WatchlistCatalog.Market describe(WatchlistCatalog.Market market) {
        var cached = listings.get(market.provider());
        return cached == null ? market : cached.markets().stream().filter(m -> m.symbol().equals(market.symbol())).findFirst().orElse(market);
    }

    public synchronized Listings listings(MarketDataProviderId provider) throws IOException, InterruptedException {
        var cached = listings.get(provider);
        if (cached != null && !cached.checkedAt().isAfter(clock.instant()) && cached.checkedAt().plusSeconds(1800).isAfter(clock.instant())) return cached;
        if (clock.instant().isBefore(listingRetry.getOrDefault(provider, Instant.MIN))) throw new IOException("Listing lookup cooling down");
        listingRetry.put(provider, clock.instant().plusSeconds(60));
        String url;
        if (provider == MarketDataProviderId.UPBIT) url = "https://api.upbit.com/v1/market/all?is_details=true";
        else {
            url = "https://data-api.binance.vision/api/v3/exchangeInfo?permissions=SPOT&symbolStatus=TRADING&showPermissionSets=false";
        }
        var root = get(provider, url);
        var rows = provider == MarketDataProviderId.UPBIT ? root : root.path("symbols");
        if (!rows.isArray()) throw new IOException("Invalid listing response");
        var symbols = new HashSet<String>();
        var markets = new ArrayList<WatchlistCatalog.Market>();
        var cautions = new HashSet<String>();
        for (var row : rows) {
            String symbol = row.path(provider == MarketDataProviderId.UPBIT ? "market" : "symbol").asString();
            if (provider == MarketDataProviderId.BINANCE_SPOT && (!"TRADING".equals(row.path("status").asString())
                    || !row.path("isSpotTradingAllowed").asBoolean() || !"USDT".equals(row.path("quoteAsset").asString()))) continue;
            if (provider == MarketDataProviderId.UPBIT && !symbol.startsWith("KRW-")) continue;
            try {
                var market = WatchlistCatalog.find(provider.name(), symbol);
                if (provider == MarketDataProviderId.BINANCE_SPOT && !market.asset().equals(row.path("baseAsset").asString())) continue;
                String name = provider == MarketDataProviderId.UPBIT ? row.path("korean_name").asString() : market.name();
                if (name == null || name.isBlank() || name.length() > 100) name = market.asset();
                if (symbols.add(symbol)) markets.add(new WatchlistCatalog.Market(provider, symbol, market.asset(), market.quote(), name));
                if (row.path("market_event").path("warning").asBoolean() || "CAUTION".equals(row.path("market_warning").asString())) cautions.add(symbol);
            } catch (IllegalArgumentException unsupported) { /* Unsupported quote/symbol syntax never becomes selectable. */ }
        }
        if (markets.isEmpty()) throw new IOException("Empty supported market catalogue");
        markets.sort(java.util.Comparator.comparing(WatchlistCatalog.Market::asset));
        var result = new Listings(Set.copyOf(symbols), clock.instant(), List.copyOf(markets), Set.copyOf(cautions));
        listings.put(provider, result);
        return result;
    }

    public synchronized Quote quote(WatchlistCatalog.Market market) throws IOException, InterruptedException {
        boolean upbit = market.provider() == MarketDataProviderId.UPBIT;
        var root = get(market.provider(), upbit ? "https://api.upbit.com/v1/ticker?markets=" + encode(market.symbol())
                : "https://data-api.binance.vision/api/v3/ticker/24hr?symbol=" + encode(market.symbol()));
        if (upbit && (!root.isArray() || root.size() != 1)) throw new IOException("Invalid Upbit ticker response");
        var row = upbit ? root.get(0) : root;
        if (!market.symbol().equals(row.path(upbit ? "market" : "symbol").asString())) throw new IOException("Ticker market mismatch");
        BigDecimal price = number(row.path(upbit ? "trade_price" : "lastPrice"));
        BigDecimal change = number(row.path(upbit ? "signed_change_rate" : "priceChangePercent"));
        if (upbit) change = change.multiply(BigDecimal.valueOf(100));
        var stamp = row.path(upbit ? "trade_timestamp" : "closeTime");
        if (!stamp.isIntegralNumber()) throw new IOException("Missing ticker timestamp");
        Instant event = Instant.ofEpochMilli(stamp.asLong());
        if (price.signum() <= 0 || event.isAfter(clock.instant().plusSeconds(5))) throw new IOException("Invalid ticker value/time");
        var volumeNode = row.path(upbit ? "acc_trade_price_24h" : "quoteVolume");
        BigDecimal volume = volumeNode.isMissingNode() || volumeNode.isNull() ? null : number(volumeNode);
        if (volume != null && volume.signum() < 0) throw new IOException("Invalid turnover");
        return new Quote(price, change, upbit ? "UTC_PREVIOUS_CLOSE" : "ROLLING_24H", event, clock.instant(), volume);
    }

    private JsonNode get(MarketDataProviderId provider, String url) throws IOException, InterruptedException {
        Instant block = cooldowns.cooldown(provider.name());
        if (block != null && clock.instant().isBefore(block)) throw new IOException("Provider cooling down");
        // One bounded worker calls this client; leave spacing even for metadata -> ticker requests.
        Thread.sleep(160);
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(5))
                .header("Accept", "application/json").header("User-Agent", "BTC-Watch-2028/0.1").GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 429 || response.statusCode() == 418) {
            Instant now = clock.instant(), until = now.plusSeconds(response.statusCode() == 418 ? 600 : 60);
            String retry = response.headers().firstValue("Retry-After").orElse("");
            try {
                Instant header = retry.matches("[0-9]{1,9}") ? now.plusSeconds(Long.parseLong(retry))
                        : ZonedDateTime.parse(retry, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                if (header.isAfter(until)) until = header;
            } catch (RuntimeException ignored) { }
            cooldowns.blockRequests(provider.name(), until);
            throw new IOException("Provider rate limit");
        }
        if (response.statusCode() != 200 || response.body().length() > 12_000_000) throw new IOException("Public market request unavailable");
        return json.readTree(response.body());
    }
    private static BigDecimal number(JsonNode node) throws IOException {
        try {
            if (!node.isNumber() && !node.isTextual()) throw new IllegalArgumentException();
            return new BigDecimal(node.asString());
        } catch (RuntimeException invalid) { throw new IOException("Invalid market number"); }
    }
    private static String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }
}
