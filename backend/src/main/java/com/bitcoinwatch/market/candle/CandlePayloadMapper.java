package com.bitcoinwatch.market.candle;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import com.bitcoinwatch.market.MarketDataProviderId;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class CandlePayloadMapper {

    private final ObjectMapper objectMapper;
    private final Clock clock;

    public CandlePayloadMapper(ObjectMapper objectMapper, Clock marketDataClock) {
        this.objectMapper = objectMapper;
        this.clock = marketDataClock;
    }

    public List<CandleData> parseBinanceRest(String payload, String symbol, CandleTimeframe timeframe)
            throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        if (!root.isArray()) {
            throw new IllegalArgumentException("Binance Candle 응답이 배열이 아닙니다.");
        }
        List<CandleData> candles = new ArrayList<>();
        for (JsonNode row : root) {
            if (!row.isArray() || row.size() < 8) {
                throw new IllegalArgumentException("Binance Candle 행 형식이 올바르지 않습니다.");
            }
            Instant openTime = Instant.ofEpochMilli(row.get(0).asLong());
            Instant closeTime = Instant.ofEpochMilli(row.get(6).asLong()).plusMillis(1);
            Instant eventTime = clock.instant();
            candles.add(candle(
                    MarketDataProviderId.BINANCE_SPOT, symbol, timeframe, openTime, closeTime,
                    decimal(row.get(1), "open"), decimal(row.get(2), "high"),
                    decimal(row.get(3), "low"), decimal(row.get(4), "close"),
                    decimal(row.get(5), "volume"), decimal(row.get(7), "quoteVolume"),
                    !closeTime.isAfter(clock.instant()), CandleSource.REST, eventTime
            ));
        }
        return candles;
    }

    public CandleData parseBinanceWebSocket(String payload, String expectedSymbol) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        JsonNode kline = root.path("k");
        String symbol = root.path("s").asText();
        if (!"kline".equals(root.path("e").asText()) || !expectedSymbol.equals(symbol)) {
            throw new IllegalArgumentException("예상하지 않은 Binance Candle 메시지입니다.");
        }
        CandleTimeframe timeframe = CandleTimeframe.fromBinanceCode(kline.path("i").asText());
        Instant openTime = Instant.ofEpochMilli(kline.path("t").asLong());
        Instant closeTime = Instant.ofEpochMilli(kline.path("T").asLong()).plusMillis(1);
        return candle(
                MarketDataProviderId.BINANCE_SPOT, symbol, timeframe, openTime,
                closeTime,
                decimal(kline.path("o"), "open"), decimal(kline.path("h"), "high"),
                decimal(kline.path("l"), "low"), decimal(kline.path("c"), "close"),
                decimal(kline.path("v"), "volume"), decimal(kline.path("q"), "quoteVolume"),
                kline.path("x").asBoolean(), CandleSource.WEBSOCKET,
                Instant.ofEpochMilli(root.path("E").asLong())
        );
    }

    public List<CandleData> parseUpbitRest(String payload, String expectedSymbol, CandleTimeframe timeframe)
            throws IOException {
        return parseUpbitRest(payload, expectedSymbol, timeframe, clock.instant());
    }

    // A request started before the boundary cannot certify that candle merely
    // because its response arrived after the boundary.
    public List<CandleData> parseUpbitRest(String payload, String expectedSymbol, CandleTimeframe timeframe,
            Instant requestedAt) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        if (!root.isArray()) {
            throw new IllegalArgumentException("Upbit Candle 응답이 배열이 아닙니다.");
        }
        List<CandleData> candles = new ArrayList<>();
        for (JsonNode item : root) {
            candles.add(parseUpbitCandle(item, expectedSymbol, timeframe, CandleSource.REST, requestedAt));
        }
        return candles;
    }

    public CandleData parseUpbitWebSocket(String payload, String expectedSymbol) throws IOException {
        JsonNode root = objectMapper.readTree(payload);
        CandleTimeframe timeframe = CandleTimeframe.fromUpbitType(root.path("type").asText());
        return parseUpbitCandle(root, expectedSymbol, timeframe, CandleSource.WEBSOCKET, null);
    }

    private CandleData parseUpbitCandle(
            JsonNode root,
            String expectedSymbol,
            CandleTimeframe timeframe,
            CandleSource source,
            Instant requestedAt
    ) {
        String symbol = root.path("market").asText(root.path("code").asText());
        if (!expectedSymbol.equals(symbol)) {
            throw new IllegalArgumentException("예상하지 않은 Upbit Candle 종목입니다: " + symbol);
        }
        String utcDateTime = root.path("candle_date_time_utc").asText();
        if (utcDateTime.isBlank()) {
            throw new IllegalArgumentException("Upbit Candle 기준 시각이 없습니다.");
        }
        Instant openTime = LocalDateTime.parse(utcDateTime).toInstant(ZoneOffset.UTC);
        Instant closeTime = timeframe.nextOpenTime(openTime);
        long timestamp = root.path("timestamp").asLong();
        Instant eventTime = timestamp > 0 ? Instant.ofEpochMilli(timestamp) : closeTime;
        return candle(
                MarketDataProviderId.UPBIT, symbol, timeframe, openTime, closeTime,
                decimal(root.path("opening_price"), "opening_price"),
                decimal(root.path("high_price"), "high_price"),
                decimal(root.path("low_price"), "low_price"),
                decimal(root.path("trade_price"), "trade_price"),
                decimal(root.path("candle_acc_trade_volume"), "candle_acc_trade_volume"),
                decimal(root.path("candle_acc_trade_price"), "candle_acc_trade_price"),
                source == CandleSource.REST && requestedAt != null && !closeTime.isAfter(requestedAt)
                        && !closeTime.isAfter(clock.instant()), source, eventTime
        );
    }

    private CandleData candle(
            MarketDataProviderId provider,
            String symbol,
            CandleTimeframe timeframe,
            Instant openTime,
            Instant closeTime,
            BigDecimal open,
            BigDecimal high,
            BigDecimal low,
            BigDecimal close,
            BigDecimal baseVolume,
            BigDecimal quoteVolume,
            boolean closed,
            CandleSource source,
            Instant eventTime
    ) {
        return new CandleData(
                provider, symbol, timeframe, openTime, closeTime, open, high, low, close,
                baseVolume, quoteVolume, closed, source, eventTime, clock.instant()
        );
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        if (node == null || node.isMissingNode() || node.isNull() || node.asText().isBlank()) {
            throw new IllegalArgumentException("Candle 필드가 없습니다: " + field);
        }
        return new BigDecimal(node.asText());
    }
}
