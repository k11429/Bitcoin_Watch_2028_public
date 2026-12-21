package com.bitcoinwatch.market;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

import com.bitcoinwatch.market.candle.CandleDataProperties;
import com.bitcoinwatch.market.candle.CandleIngestionService;
import com.bitcoinwatch.market.candle.CandlePayloadMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
final class BinanceMarketDataProvider extends AbstractWebSocketTickerProvider {

    private final ObjectMapper objectMapper;
    private final CandleDataProperties candleProperties;
    private final CandlePayloadMapper candleMapper;
    private final CandleIngestionService candleIngestionService;

    @Autowired
    BinanceMarketDataProvider(
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            MarketDataProperties properties,
            Clock clock,
            ObjectMapper objectMapper,
            CandleDataProperties candleProperties,
            CandlePayloadMapper candleMapper,
            CandleIngestionService candleIngestionService
    ) {
        super(httpClient, scheduler, properties, properties.binance(), clock);
        this.objectMapper = objectMapper;
        this.candleProperties = candleProperties;
        this.candleMapper = candleMapper;
        this.candleIngestionService = candleIngestionService;
    }

    BinanceMarketDataProvider(
            HttpClient httpClient,
            ScheduledExecutorService scheduler,
            MarketDataProperties properties,
            Clock clock,
            ObjectMapper objectMapper
    ) {
        super(httpClient, scheduler, properties, properties.binance(), clock);
        this.objectMapper = objectMapper;
        this.candleProperties = null;
        this.candleMapper = null;
        this.candleIngestionService = null;
    }

    @Override
    public MarketDataProviderId id() {
        return MarketDataProviderId.BINANCE_SPOT;
    }

    @Override
    protected MarketTicker parseRestTicker(String payload) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        return ticker(
                root.path("symbol").asText(),
                decimal(root, "lastPrice"),
                decimal(root, "priceChangePercent").movePointLeft(2),
                decimal(root, "quoteVolume"),
                root.path("closeTime").asLong(),
                MarketDataTransport.REST
        );
    }

    @Override
    protected MarketTicker parseWebSocketTicker(String payload) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        return ticker(
                root.path("s").asText(),
                decimal(root, "c"),
                decimal(root, "P").movePointLeft(2),
                decimal(root, "q"),
                root.path("E").asLong(),
                MarketDataTransport.WEBSOCKET
        );
    }

    @Override
    protected Optional<String> subscriptionMessage() {
        if (candleProperties == null || !candleProperties.enabled()) {
            return Optional.empty();
        }
        List<String> streams = candleProperties.timeframes().stream()
                .map(timeframe -> "\"" + symbol().toLowerCase() + "@kline_" + timeframe.binanceCode() + "\"")
                .toList();
        return Optional.of("{\"method\":\"SUBSCRIBE\",\"params\":["
                + String.join(",", streams) + "],\"id\":2028}");
    }

    @Override
    protected boolean handleNonTickerWebSocketPayload(String payload) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        if (root.has("result")) {
            return true;
        }
        if (!"kline".equals(root.path("e").asText())) {
            return false;
        }
        if (candleMapper != null && candleIngestionService != null) {
            candleIngestionService.upsert(candleMapper.parseBinanceWebSocket(payload, symbol()));
        }
        return true;
    }

    private MarketTicker ticker(
            String symbol,
            BigDecimal price,
            BigDecimal signedChangeRate,
            BigDecimal quoteVolume,
            long epochMillis,
            MarketDataTransport transport
    ) {
        if (!symbol().equals(symbol) || epochMillis <= 0) {
            throw new IllegalArgumentException("Unexpected Binance ticker payload");
        }
        return new MarketTicker(
                id(),
                symbol,
                "BTC",
                "USDT",
                price,
                signedChangeRate,
                quoteVolume,
                Instant.ofEpochMilli(epochMillis),
                clock.instant(),
                transport
        );
    }

    private static BigDecimal decimal(JsonNode root, String field) {
        JsonNode value = root.path(field);
        if (value.isMissingNode() || value.isNull() || value.asText().isBlank()) {
            throw new IllegalArgumentException("Missing Binance field: " + field);
        }
        return new BigDecimal(value.asText());
    }
}
