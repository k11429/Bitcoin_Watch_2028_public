package com.bitcoinwatch.market.derivatives;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class FundingQuoteClient {
    private final DerivativesClient client;
    private final DerivativesProperties properties;
    private final DerivativesPayloadMapper schedules;
    private final ObjectMapper json;
    private final Clock clock;

    public FundingQuoteClient(DerivativesClient client, DerivativesProperties properties,
            DerivativesPayloadMapper schedules, ObjectMapper json, Clock marketDataClock) {
        this.client = client; this.properties = properties; this.schedules = schedules;
        this.json = json; this.clock = marketDataClock;
    }
    public FundingQuote fetch(String provider) throws IOException, InterruptedException {
        if (!java.util.List.of("BYBIT", "BINANCE_FUTURES").contains(provider)) throw new IllegalArgumentException("Invalid provider");
        boolean bybit = provider.equals("BYBIT");
        var base = bybit ? properties.bybitBaseUri() : properties.binanceBaseUri();
        String path = bybit ? "/v5/market/tickers?category=linear&symbol=BTCUSDT" : "/fapi/v1/premiumIndex?symbol=BTCUSDT";
        String payload = client.get(base, path);
        Integer minutes = null;
        if (!bybit) {
            // Missing BTCUSDT in fundingInfo does NOT establish an eight-hour schedule.
            try {
                var rows = schedules.fundingSchedules(provider, client.get(base, "/fapi/v1/fundingInfo"),
                        clock.instant(), base.resolve("/fapi/v1/fundingInfo").toString());
                if (rows.size() == 1) minutes = rows.getFirst().intervalMinutes();
            } catch (IOException | RuntimeException unavailable) { /* Raw quote remains independently useful. */ }
        }
        return parse(provider, payload, clock.instant(), base.resolve(path).toString(), minutes);
    }
    FundingQuote parse(String provider, String payload, Instant received, String source, Integer minutes) {
        JsonNode root = json.readTree(payload), row = root;
        boolean bybit = provider.equals("BYBIT");
        if (bybit) {
            if (!root.path("retCode").asText().equals("0") || !root.path("result").path("category").asText().equals("linear"))
                throw new IllegalArgumentException("Invalid ticker response");
            var list = root.path("result").path("list");
            if (!list.isArray() || list.size() != 1) throw new IllegalArgumentException("Invalid ticker rows");
            row = list.get(0);
            String hours = row.path("fundingIntervalHour").asText("");
            if (!hours.isBlank()) minutes = new BigDecimal(hours).multiply(BigDecimal.valueOf(60)).intValueExact();
        }
        if (!row.path("symbol").asText().equals("BTCUSDT")) throw new IllegalArgumentException("Invalid ticker symbol");
        return new FundingQuote(provider, millis(root.path("time")), received, source,
                new BigDecimal(row.path(bybit ? "fundingRate" : "lastFundingRate").asText()),
                millis(row.path("nextFundingTime")), minutes);
    }
    private static Instant millis(JsonNode value) { return Instant.ofEpochMilli(Long.parseLong(value.asText())); }
}
