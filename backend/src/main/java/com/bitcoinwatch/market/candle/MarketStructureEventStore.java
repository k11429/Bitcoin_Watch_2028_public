package com.bitcoinwatch.market.candle;

import com.bitcoinwatch.analysis.structure.SupportResistanceEvent;
import com.bitcoinwatch.analysis.structure.SupportResistanceEventEngine;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Repository
public class MarketStructureEventStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final SupportResistanceEventEngine engine;

    public MarketStructureEventStore(JdbcTemplate jdbc, ObjectMapper json, SupportResistanceEventEngine engine) {
        this.jdbc = jdbc; this.json = json; this.engine = engine;
    }

    /** The scope lock serializes browser polling; stable IDs and frozen payloads survive process restarts. */
    @Transactional
    public List<SupportResistanceEvent> evaluate(String provider, String symbol, CandleTimeframe timeframe,
            List<SupportResistanceEventEngine.Candle> candles, Instant now) {
        String scope = provider + "/" + symbol + "/" + timeframe.code();
        var locked = jdbc.queryForList("SELECT scope_key FROM market_zone_event_scope WHERE scope_key=? FOR UPDATE", String.class, scope);
        if (locked.size() != 1) throw new IllegalArgumentException("Unsupported Zone event scope");
        Instant from = candles.isEmpty() ? now : candles.getFirst().bar().openTime();
        var prior = new LinkedHashMap<String, SupportResistanceEvent>();
        jdbc.query("""
                SELECT payload_json FROM market_zone_event
                WHERE scope_key=? AND (occurred_at>=? OR event_state IN ('BREAK','CONFIRMED'))
                ORDER BY occurred_at DESC
                """, (r, i) -> json.readValue(r.getString(1), SupportResistanceEvent.class), scope, Timestamp.from(from))
                .forEach(event -> prior.put(event.id(), event));
        jdbc.query("SELECT payload_json FROM market_zone_event WHERE scope_key=? ORDER BY occurred_at DESC LIMIT 12",
                (r, i) -> json.readValue(r.getString(1), SupportResistanceEvent.class), scope)
                .forEach(event -> prior.putIfAbsent(event.id(), event));
        Instant through = candles.stream().map(SupportResistanceEventEngine.Candle::closeTime).max(Comparator.naturalOrder()).orElse(null);
        Instant received = candles.stream().map(SupportResistanceEventEngine.Candle::receivedAt).max(Comparator.naturalOrder()).orElse(null);
        var watermark = jdbc.queryForObject("SELECT evaluated_at,closed_through,received_through FROM market_zone_event_scope WHERE scope_key=?",
                (r, i) -> new Watermark(instant(r.getTimestamp(1)), instant(r.getTimestamp(2)), instant(r.getTimestamp(3))), scope);
        if (watermark != null && (older(now, watermark.evaluated()) || older(through, watermark.closed()) || older(received, watermark.received())))
            return sorted(prior);
        String fingerprint = UUID.nameUUIDFromBytes((SupportResistanceEventEngine.RULE_VERSION
                + json.writeValueAsString(candles))
                .getBytes(StandardCharsets.UTF_8)).toString();
        String previousFingerprint = jdbc.queryForObject("SELECT input_fingerprint FROM market_zone_event_scope WHERE scope_key=?", String.class, scope);
        if (fingerprint.equals(previousFingerprint)) return sorted(prior);
        List<SupportResistanceEvent> calculated = engine.analyze(provider, symbol, timeframe.code(), candles,
                List.copyOf(prior.values()), timeframe::nextOpenTime, now);
        for (var event : calculated) {
            if (event.equals(prior.get(event.id()))) continue;
            if (prior.containsKey(event.id())) {
                jdbc.update("UPDATE market_zone_event SET event_state=?,payload_json=? WHERE id=? AND scope_key=?",
                        event.state(), json.writeValueAsString(event), event.id(), scope);
            } else {
                jdbc.update("INSERT INTO market_zone_event (id,scope_key,occurred_at,first_detected_at,event_state,payload_json) VALUES (?,?,?,?,?,?)",
                        event.id(), scope, Timestamp.from(event.occurredAt()), Timestamp.from(event.firstDetectedAt()),
                        event.state(), json.writeValueAsString(event));
            }
        }
        jdbc.update("UPDATE market_zone_event_scope SET input_fingerprint=?,evaluated_at=?,closed_through=?,received_through=? WHERE scope_key=?",
                fingerprint, timestamp(now), timestamp(through), timestamp(received), scope);
        return calculated;
    }

    private record Watermark(Instant evaluated, Instant closed, Instant received) { }
    private boolean older(Instant next, Instant previous) { return previous != null && (next == null || next.isBefore(previous)); }
    private Instant instant(Timestamp value) { return value == null ? null : value.toInstant(); }
    private Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }
    private List<SupportResistanceEvent> sorted(LinkedHashMap<String, SupportResistanceEvent> events) {
        return events.values().stream().sorted(Comparator.comparing(SupportResistanceEvent::occurredAt).reversed()
                .thenComparing(SupportResistanceEvent::id)).toList();
    }
}
