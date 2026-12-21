package com.bitcoinwatch.market;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ScheduledExecutorService;

import com.bitcoinwatch.market.candle.CandleDataProperties;
import com.bitcoinwatch.market.candle.CandleIngestionService;
import com.bitcoinwatch.market.candle.CandlePayloadMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
final class UpbitMarketDataProvider extends AbstractWebSocketTickerProvider {

    private final ObjectMapper objectMapper;
    private final CandleDataProperties candleProperties;
    private final CandlePayloadMapper candleMapper;
    private final CandleIngestionService candleIngestionService;

    @Autowired
    UpbitMarketDataProvider(
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            MarketDataProperties properties,
            Clock clock,
            ObjectMapper objectMapper,
            CandleDataProperties candleProperties,
            CandlePayloadMapper candleMapper,
            CandleIngestionService candleIngestionService
    ) {
        super(httpClient, scheduler, properties, properties.upbit(), clock);
        this.objectMapper = objectMapper;
        this.candleProperties = candleProperties;
        this.candleMapper = candleMapper;
        this.candleIngestionService = candleIngestionService;
    }

    UpbitMarketDataProvider(
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            MarketDataProperties properties,
            Clock clock,
            ObjectMapper objectMapper
    ) {
        super(httpClient, scheduler, properties, properties.upbit(), clock);
        this.objectMapper = objectMapper;
        this.candleProperties = null;
        this.candleMapper = null;
        this.candleIngestionService = null;
    }

    @Override
    public MarketDataProviderId id() {
        return MarketDataProviderId.UPBIT;
    }

    @Override
    protected MarketTicker parseRestTicker(String payload) throws IOException {
        JsonNode response = objectMapper.readTree(payload);
        if (!response.isArray() || response.isEmpty()) {
            throw new IllegalArgumentException("Empty Upbit REST ticker payload");
        }
        return ticker(response.get(0), "market", MarketDataTransport.REST);
    }

    @Override
    protected MarketTicker parseWebSocketTicker(String payload) throws IOException {
        return ticker(objectMapper.readTree(payload), "code", MarketDataTransport.WEBSOCKET);
    }

    @Override
    protected Optional<String> subscriptionMessage() {
        String ticket = "btc-watch-" + UUID.randomUUID();
        StringBuilder request = new StringBuilder("[{\"ticket\":\"").append(ticket).append("\"},")
                .append("{\"type\":\"ticker\",\"codes\":[\"").append(symbol()).append("\"]}");
        if (candleProperties != null && candleProperties.enabled()) {
            candleProperties.timeframes().stream()
                    .filter(timeframe -> timeframe.supportsUpbitWebSocket())
                    .forEach(timeframe -> request.append(",{\"type\":\"candle.")
                            .append(timeframe.upbitMinuteUnit()).append("m\",\"codes\":[\"")
                            .append(symbol()).append("\"]}"));
        }
        return Optional.of(request.append(",{\"format\":\"DEFAULT\"}]").toString());
    }

    @Override
    protected boolean handleNonTickerWebSocketPayload(String payload) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        if (!root.path("type").asText().startsWith("candle.")) {
            return false;
        }
        if (candleMapper != null && candleIngestionService != null) {
            candleIngestionService.upsert(candleMapper.parseUpbitWebSocket(payload, symbol()));
        }
        return true;
    }

    private MarketTicker ticker(JsonNode root, String symbolField, MarketDataTransport transport) {
        String symbol = root.path(symbolField).asText();
        long epochMillis = root.path("timestamp").asLong();
        if (!symbol().equals(symbol) || epochMillis <= 0) {
            throw new IllegalArgumentException("Unexpected Upbit ticker payload");
        }
        return new MarketTicker(
                id(),
                symbol,
                "BTC",
                "KRW",
                decimal(root, "trade_price"),
                decimal(root, "signed_change_rate"),
                decimal(root, "acc_trade_price_24h"),
                Instant.ofEpochMilli(epochMillis),
                clock.instant(),
                transport
        );
    }

    private static BigDecimal decimal(JsonNode root, String field) {
        JsonNode value = root.path(field);
        if (value.isMissingNode() || value.isNull() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing Upbit field: " + field);
        }
        return new BigDecimal(value.asText());
    }
}
