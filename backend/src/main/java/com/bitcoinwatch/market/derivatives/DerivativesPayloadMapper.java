package com.bitcoinwatch.market.derivatives;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import com.bitcoinwatch.market.derivatives.DerivativesSnapshot.Point;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
public class DerivativesPayloadMapper {
    private final ObjectMapper json;
    public DerivativesPayloadMapper(ObjectMapper json) { this.json = json; }

    public DerivativesSnapshot parse(String provider, String fundingJson, String oiJson, String priceJson,
            Instant receivedAt, String source) {
        boolean bybit = provider.equals("BYBIT");
        JsonNode funding = rows(fundingJson, bybit), oi = rows(oiJson, bybit), prices = rows(priceJson, bybit);
        List<Point> rates = fundingPoints(funding, bybit), interests = new ArrayList<>(), pricePoints = new ArrayList<>();
        boolean convertedBothSides = false;
        for (JsonNode row : oi) {
            if (!bybit) requireSymbol(row);
            BigDecimal value;
            if (!bybit) value = number(row.get("sumOpenInterest"));
            else if (row.hasNonNull("singleOpenInterest")) value = number(row.get("singleOpenInterest"));
            else {
                // Bybit documents openInterest as both sides; normalize it to a single-side BTC quantity.
                value = number(row.get("openInterest")).divide(BigDecimal.valueOf(2));
                convertedBothSides = true;
            }
            positive(value);
            interests.add(new Point(time(row, "timestamp"), value));
        }
        for (JsonNode row : prices) {
            if (!row.isArray() || row.size() < 2) throw new IllegalArgumentException("가격 봉 형식 오류");
            BigDecimal price = number(row.get(1));
            positive(price);
            pricePoints.add(new Point(Instant.ofEpochMilli(Long.parseLong(row.get(0).asText())), price));
        }
        return new DerivativesSnapshot(provider, receivedAt, source, sorted(rates), sorted(interests), sorted(pricePoints),
                bybit ? convertedBothSides ? "BYBIT_BOTH_SIDES_DIVIDED_BY_TWO" : "BYBIT_SINGLE_SIDE" : "BINANCE_REPORTED_BTC");
    }

    /** Raw page bounds/count include duplicates and irregular rates, which still occupy API page slots. */
    FundingPage fundingPage(String provider, String payload) {
        if (!List.of("BINANCE_FUTURES", "BYBIT").contains(provider))
            throw new IllegalArgumentException("Unsupported Funding provider");
        boolean bybit = provider.equals("BYBIT");
        JsonNode data = rows(payload, bybit);
        Instant first = null, last = null;
        for (JsonNode row : data) {
            requireSymbol(row);
            Instant at = time(row, bybit ? "fundingRateTimestamp" : "fundingTime");
            if (first == null || at.isBefore(first)) first = at;
            if (last == null || at.isAfter(last)) last = at;
        }
        return new FundingPage(sorted(fundingPoints(data, bybit)), data.size(), first, last);
    }

    record FundingPage(List<Point> points, int rawRowCount, Instant firstAt, Instant lastAt) { }

    private List<Point> fundingPoints(JsonNode data, boolean bybit) {
        List<Point> rates = new ArrayList<>();
        for (JsonNode row : data) {
            requireSymbol(row);
            if (!bybit && row.hasNonNull("rateType") && !row.get("rateType").asText().equals("Regular")) continue;
            rates.add(new Point(time(row, bybit ? "fundingRateTimestamp" : "fundingTime"), number(row.get("fundingRate"))));
        }
        return rates;
    }

    public List<FundingSchedule> fundingSchedules(String provider, String payload, Instant receivedAt, String source) {
        boolean bybit = provider.equals("BYBIT");
        JsonNode data = rows(payload, bybit);
        List<FundingSchedule> result = new ArrayList<>();
        for (JsonNode row : data) if (row.path("symbol").asText().equals("BTCUSDT")) {
            // Binance returns adjusted contracts only. Absence is not an implicit eight-hour contract.
            String key = bybit ? "fundingInterval" : "fundingIntervalHours";
            int minutes = Math.multiplyExact(number(row.get(key)).intValueExact(), bybit ? 1 : 60);
            result.add(FundingSchedule.observed(provider, minutes, source, receivedAt));
        }
        if (result.size() > 1) throw new IllegalArgumentException("Duplicate Funding schedule");
        return List.copyOf(result);
    }

    private JsonNode rows(String payload, boolean bybit) {
        JsonNode root = json.readTree(payload);
        if (bybit) {
            if (!root.hasNonNull("retCode") || root.get("retCode").asInt(-1) != 0)
                throw new IllegalArgumentException("Bybit API 오류 응답");
            JsonNode result = root.path("result");
            if (!result.path("category").asText().equals("linear")) throw new IllegalArgumentException("선형 계약이 아님");
            if (result.hasNonNull("symbol")) requireSymbol(result);
            root = result.path("list");
        }
        if (!root.isArray()) throw new IllegalArgumentException("파생시장 목록 형식 오류");
        return root;
    }

    private void requireSymbol(JsonNode row) {
        if (!row.path("symbol").asText().equals("BTCUSDT")) throw new IllegalArgumentException("BTCUSDT 계약이 아님");
    }
    private Instant time(JsonNode row, String key) { return Instant.ofEpochMilli(Long.parseLong(row.path(key).asText())); }
    private BigDecimal number(JsonNode value) {
        if (value == null || value.isNull() || value.asText().isBlank()) throw new IllegalArgumentException("필수 숫자 누락");
        return new BigDecimal(value.asText());
    }
    private void positive(BigDecimal value) {
        if (value.signum() <= 0) throw new IllegalArgumentException("가격/OI는 양수여야 합니다.");
    }
    private List<Point> sorted(List<Point> points) {
        var map = new TreeMap<Instant, Point>();
        for (Point point : points) {
            Point old = map.putIfAbsent(point.at(), point);
            if (old != null && old.value().compareTo(point.value()) != 0) throw new IllegalArgumentException("동일 시각 값 충돌");
        }
        return List.copyOf(map.values());
    }
}
