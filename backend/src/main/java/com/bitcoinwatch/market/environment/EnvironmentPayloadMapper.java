package com.bitcoinwatch.market.environment;

import java.math.BigDecimal;
import java.io.StringReader;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;
import org.xml.sax.helpers.DefaultHandler;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot.Point;

@Component
public class EnvironmentPayloadMapper {
    private final ObjectMapper json;
    public EnvironmentPayloadMapper(ObjectMapper json) { this.json = json; }

    public EnvironmentSnapshot cboe(String csv, Instant receivedAt) {
        String[] lines = csv.replace("\uFEFF", "").strip().split("\\R");
        if (!lines[0].equals("DATE,OPEN,HIGH,LOW,CLOSE")) throw new IllegalArgumentException("Cboe CSV header mismatch");
        var dateFormat = DateTimeFormatter.ofPattern("MM/dd/uuuu").withResolverStyle(ResolverStyle.STRICT);
        List<Point> points = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].isBlank()) continue;
            String[] row = lines[i].split(",", -1);
            if (row.length != 5) throw new IllegalArgumentException("Cboe row mismatch");
            Instant start = LocalDate.parse(row[0], dateFormat).atStartOfDay().toInstant(ZoneOffset.UTC);
            if (row[4].isBlank() || row[4].equals(".")) continue;
            BigDecimal close = new BigDecimal(row[4]);
            if (close.signum() < 0) throw new IllegalArgumentException("Negative VIX");
            points.add(new Point(start, start.plusSeconds(86400), close));
        }
        return new EnvironmentSnapshot("FRED_VIX", receivedAt, Map.of("VIX", sorted(points)), "CBOE",
                EnvironmentMetric.VIX.source, List.of());
    }

    public EnvironmentSnapshot treasury(String xml, Instant receivedAt) {
        final String atom = "http://www.w3.org/2005/Atom";
        final String data = "http://schemas.microsoft.com/ado/2007/08/dataservices";
        final String metadata = data + "/metadata";
        try {
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            var root = builder.parse(new InputSource(new StringReader(xml))).getDocumentElement();
            if (!atom.equals(root.getNamespaceURI()) || !"feed".equals(root.getLocalName()))
                throw new IllegalArgumentException("Treasury feed mismatch");
            var titles = root.getElementsByTagNameNS(atom, "title");
            if (titles.getLength() == 0 || !"DailyTreasuryYieldCurveRateData".equals(titles.item(0).getTextContent().strip()))
                throw new IllegalArgumentException("Not nominal Treasury yield curve");
            var links = root.getElementsByTagNameNS(atom, "link");
            for (int i = 0; i < links.getLength(); i++)
                if ("next".equals(((Element) links.item(i)).getAttribute("rel")))
                    throw new IllegalArgumentException("Treasury response truncated");
            List<Point> points = new ArrayList<>();
            var entries = root.getElementsByTagNameNS(atom, "entry");
            for (int i = 0; i < entries.getLength(); i++) {
                var entry = (Element) entries.item(i);
                var dates = entry.getElementsByTagNameNS(data, "NEW_DATE");
                var yields = entry.getElementsByTagNameNS(data, "BC_10YEAR");
                if (dates.getLength() != 1 || yields.getLength() != 1) throw new IllegalArgumentException("Treasury fields mismatch");
                var date = LocalDateTime.parse(dates.item(0).getTextContent().strip());
                if (!date.toLocalTime().equals(java.time.LocalTime.MIDNIGHT)) throw new IllegalArgumentException("Not daily Treasury data");
                var yield = (Element) yields.item(0);
                if ("true".equals(yield.getAttributeNS(metadata, "null")) || "1".equals(yield.getAttributeNS(metadata, "null"))) continue;
                String raw = yield.getTextContent().strip();
                if (raw.isEmpty() || raw.equals("N/A")) continue;
                Instant start = date.toInstant(ZoneOffset.UTC);
                points.add(new Point(start, start.plusSeconds(86400), new BigDecimal(raw)));
            }
            return new EnvironmentSnapshot("FRED_YIELD", receivedAt, Map.of("YIELD_10Y", sorted(points)),
                    "US_TREASURY", EnvironmentMetric.YIELD_10Y.source, List.of());
        } catch (Exception failure) {
            throw new IllegalArgumentException("Invalid Treasury XML", failure);
        }
    }

    public EnvironmentSnapshot fred(String provider, String csv, Instant receivedAt) {
        if (!provider.equals("FRED_VIX") && !provider.equals("FRED_YIELD")) throw new IllegalArgumentException("Unknown FRED provider");
        String code = provider.equals("FRED_VIX") ? "VIXCLS" : "DGS10";
        String id = provider.equals("FRED_VIX") ? "VIX" : "YIELD_10Y";
        String[] lines = csv.replace("\uFEFF", "").strip().split("\\R");
        if (lines.length == 0 || !lines[0].equals("observation_date," + code) && !lines[0].equals("DATE," + code))
            throw new IllegalArgumentException("FRED CSV header mismatch");
        List<Point> points = new ArrayList<>();
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].isBlank()) continue;
            String[] row = lines[i].split(",", -1);
            if (row.length != 2) throw new IllegalArgumentException("FRED row mismatch");
            Instant start = LocalDate.parse(row[0]).atStartOfDay().toInstant(ZoneOffset.UTC);
            if (row[1].isBlank() || row[1].equals(".")) continue; // Holidays are missing, never zero.
            BigDecimal value = new BigDecimal(row[1]);
            if (id.equals("VIX") && value.signum() < 0) throw new IllegalArgumentException("Negative VIX");
            points.add(new Point(start, start.plusSeconds(86400), value));
        }
        return new EnvironmentSnapshot(provider, receivedAt, Map.of(id, sorted(points)));
    }

    public EnvironmentSnapshot crypto(String payload, Instant receivedAt) {
        JsonNode data = json.readTree(payload).path("data");
        Instant at = Instant.ofEpochSecond(Long.parseLong(data.path("updated_at").asText()));
        Map<String, List<Point>> values = new LinkedHashMap<>();
        put(values, "BTC_DOMINANCE", data.path("market_cap_percentage").get("btc"), at, at, true);
        put(values, "ETH_DOMINANCE", data.path("market_cap_percentage").get("eth"), at, at, true);
        put(values, "MARKET_CAP", data.path("total_market_cap").get("usd"), at, at, false);
        put(values, "VOLUME_24H", data.path("total_volume").get("usd"), at.minusSeconds(86400), at, false);
        if (values.containsKey("BTC_DOMINANCE") && values.containsKey("ETH_DOMINANCE")
                && values.get("BTC_DOMINANCE").getFirst().value().add(values.get("ETH_DOMINANCE").getFirst().value()).compareTo(BigDecimal.valueOf(100)) > 0)
            throw new IllegalArgumentException("Invalid dominance sum");
        return new EnvironmentSnapshot("COINGECKO", receivedAt, values);
    }

    public EnvironmentSnapshot onchain(String payload, Instant receivedAt) {
        JsonNode root = json.readTree(payload), rows = root.path("data");
        if (!rows.isArray()) throw new IllegalArgumentException("Coin Metrics rows missing");
        if (root.hasNonNull("next_page_token") || root.hasNonNull("next_page_url"))
            throw new IllegalArgumentException("Coin Metrics response truncated");
        Map<String, List<Point>> values = new LinkedHashMap<>();
        for (JsonNode row : rows) {
            if (!row.path("asset").asText().equals("btc")) throw new IllegalArgumentException("Not BTC");
            Instant start = Instant.parse(row.path("time").asText());
            if (!start.equals(start.truncatedTo(java.time.temporal.ChronoUnit.DAYS))) throw new IllegalArgumentException("Not daily UTC data");
            for (var field : Map.of("MVRV", "CapMVRVCur", "ACTIVE_ADDRESSES", "AdrActCnt", "TRANSACTIONS", "TxCnt").entrySet())
                put(values, field.getKey(), row.get(field.getValue()), start, start.plusSeconds(86400), false);
        }
        values.replaceAll((id, points) -> sorted(points));
        return new EnvironmentSnapshot("COINMETRICS", receivedAt, values);
    }

    private void put(Map<String, List<Point>> target, String id, JsonNode node, Instant start, Instant end, boolean percent) {
        if (node == null || node.isNull() || node.asText().isBlank()) return;
        BigDecimal value = new BigDecimal(node.asText());
        if (value.signum() < 0 || percent && value.compareTo(BigDecimal.valueOf(100)) > 0)
            throw new IllegalArgumentException("Metric out of range");
        if ((id.equals("MVRV") || id.equals("MARKET_CAP")) && value.signum() == 0) throw new IllegalArgumentException("Invalid zero denominator-derived metric");
        target.computeIfAbsent(id, unused -> new ArrayList<>()).add(new Point(start, end, value));
    }
    private List<Point> sorted(List<Point> points) {
        var sorted = new TreeMap<Instant, Point>();
        for (Point point : points) {
            Point old = sorted.putIfAbsent(point.start(), point);
            if (old != null && !old.equals(point)) throw new IllegalArgumentException("Conflicting duplicate metric");
        }
        return List.copyOf(sorted.values());
    }
}
