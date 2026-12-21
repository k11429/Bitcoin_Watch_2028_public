package com.bitcoinwatch.market.history;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.analysis.regime.CompositeRegimeContext;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;

@Service
public class MarketHistoryStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;
    public MarketHistoryStore(JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock) {
        this.jdbc = jdbc; this.json = json; this.clock = marketDataClock;
    }
    public record Restored<T>(T snapshot, Instant attemptedAt, String status) { }
    public record ObservationVersion(String id, int revision, String provider, String metric, String market,
            String unit, String definitionVersion, String basis, String source, Instant start, Instant end,
            BigDecimal value, Instant firstReceivedAt, Instant publishedAt) { }
    public record CollectorStatus(String collector, Instant attemptedAt, Instant successAt, String status) { }
    public record SnapshotSummary(String id, Instant evaluatedAt, Instant storedAt, String market, String ruleVersion) { }

    @Transactional
    public void saveEnvironment(EnvironmentSnapshot snapshot, Instant attemptedAt) {
        save(snapshot.provider(), snapshot.receivedAt(), attemptedAt, json.writeValueAsString(snapshot), HistoryBatchMapper.environment(snapshot));
    }
    @Transactional
    public void saveDerivatives(DerivativesSnapshot snapshot, Instant attemptedAt) {
        save(snapshot.provider(), snapshot.receivedAt(), attemptedAt, json.writeValueAsString(snapshot), HistoryBatchMapper.derivatives(snapshot));
    }
    private void lock(String collector) {
        var found = jdbc.queryForList("SELECT collector FROM market_collection_state WHERE collector=? FOR UPDATE", String.class, collector);
        if (found.size() != 1) throw new IllegalArgumentException("Unknown collector");
    }
    @Transactional
    public void saveSentiment(com.bitcoinwatch.market.sentiment.FearGreedSnapshot snapshot, Instant attemptedAt) {
        var points = snapshot.points().stream().map(p -> new HistoryObservation(
                com.bitcoinwatch.market.sentiment.FearGreedSnapshot.PROVIDER, "FEAR_GREED", "BTC", "points",
                "alternative-fng-v1", "daily-provider-timestamp", com.bitcoinwatch.market.sentiment.FearGreedSnapshot.SOURCE,
                p.at(), p.at(), BigDecimal.valueOf(p.value()), snapshot.receivedAt())).toList();
        save(com.bitcoinwatch.market.sentiment.FearGreedSnapshot.PROVIDER, snapshot.receivedAt(), attemptedAt,
                json.writeValueAsString(snapshot), points);
    }
    private void save(String collector, Instant receivedAt, Instant attemptedAt, String payload, List<HistoryObservation> points) {
        lock(collector);
        Instant completed = clock.instant();
        if (receivedAt.isAfter(completed) || attemptedAt.isAfter(completed)) throw new IllegalArgumentException("Future collection");
        String run = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO market_collection_run VALUES (?,?,?,?,?,?,?)", run, collector, ts(attemptedAt), ts(completed), ts(receivedAt), "SUCCESS", points.size());
        var linked = new LinkedHashSet<String>();
        for (var point : points) linked.add(savePoint(point));
        for (String id : linked) jdbc.update("INSERT INTO market_collection_observation VALUES (?,?)", run, id);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=?,last_success_at=?,last_status='SUCCESS',snapshot_json=? WHERE collector=?",
                ts(attemptedAt), ts(completed), payload, collector);
    }
    String savePoint(HistoryObservation p) {
        if (p.value() == null || p.start().isAfter(p.end()) || p.end().isAfter(p.receivedAt()) || p.receivedAt().isAfter(clock.instant()))
            throw new IllegalArgumentException("Invalid observation period/value");
        String value = p.value().stripTrailingZeros().toPlainString();
        if (value.length() > 128) throw new IllegalArgumentException("Observation precision exceeds storage contract");
        String key = hash(json.writeValueAsString(List.of(p.provider(), p.metric(), p.market(), p.unit(), p.definitionVersion(),
                p.basis(), p.source(), p.start().toString(), p.end().toString())));
        var previous = jdbc.query("SELECT id,revision,value_text FROM market_observation_version WHERE observation_key=? ORDER BY revision DESC LIMIT 1",
                (r, i) -> new Previous(r.getString(1), r.getInt(2), r.getString(3)), key);
        if (!previous.isEmpty() && new BigDecimal(previous.getFirst().value()).compareTo(p.value()) == 0) return previous.getFirst().id();
        int revision = previous.isEmpty() ? 1 : previous.getFirst().revision() + 1;
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO market_observation_version
                (id,observation_key,revision,provider,metric,market,unit,definition_version,basis,source,
                 period_start,period_end,value_text,first_received_at,published_at)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NULL)
                """, id, key, revision, p.provider(), p.metric(), p.market(), p.unit(), p.definitionVersion(), p.basis(), p.source(),
                ts(p.start()), ts(p.end()), value, ts(p.receivedAt()));
        return id;
    }
    private record Previous(String id, int revision, String value) { }

    @Transactional
    public void recordFailure(String collector, Instant attemptedAt, String category) {
        if (!List.of("SOURCE_ERROR", "STORAGE_ERROR").contains(category)) throw new IllegalArgumentException("Invalid category");
        lock(collector);
        jdbc.update("INSERT INTO market_collection_run VALUES (?,?,?,?,NULL,?,0)", UUID.randomUUID().toString(), collector,
                ts(attemptedAt), ts(clock.instant()), category);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=?,last_status=? WHERE collector=?", ts(attemptedAt), category, collector);
    }
    public <T> Optional<Restored<T>> restore(String collector, Class<T> type) {
        return jdbc.query("SELECT snapshot_json,last_attempt_at,last_status FROM market_collection_state WHERE collector=? AND snapshot_json IS NOT NULL",
                (r, i) -> new Restored<>(json.readValue(r.getString(1), type), instant(r.getTimestamp(2)), r.getString(3)), collector).stream().findFirst();
    }
    public List<CollectorStatus> status() {
        return jdbc.query("SELECT collector,last_attempt_at,last_success_at,last_status FROM market_collection_state ORDER BY collector",
                (r, i) -> new CollectorStatus(r.getString(1), instant(r.getTimestamp(2)), instant(r.getTimestamp(3)), r.getString(4)));
    }
    public List<ObservationVersion> observations(String metric, String provider, String market, Instant from, Instant to, Instant asOf, int limit) {
        validateRange(from, to, asOf, limit);
        return jdbc.query("""
                SELECT o.* FROM market_observation_version o
                WHERE metric=? AND provider=? AND market=? AND period_end>=? AND period_end<=?
                  AND period_end<=? AND first_received_at<=? AND (published_at IS NULL OR published_at<=?)
                  AND NOT EXISTS (SELECT 1 FROM market_observation_version n WHERE n.observation_key=o.observation_key
                    AND n.revision>o.revision AND n.first_received_at<=? AND (n.published_at IS NULL OR n.published_at<=?))
                ORDER BY period_end DESC, observation_key LIMIT ?
                """, (r, i) -> new ObservationVersion(r.getString("id"), r.getInt("revision"), r.getString("provider"), r.getString("metric"),
                r.getString("market"), r.getString("unit"), r.getString("definition_version"), r.getString("basis"), r.getString("source"),
                instant(r.getTimestamp("period_start")), instant(r.getTimestamp("period_end")), new BigDecimal(r.getString("value_text")),
                instant(r.getTimestamp("first_received_at")), instant(r.getTimestamp("published_at"))),
                metric, provider, market, ts(from), ts(to), ts(asOf), ts(asOf), ts(asOf), ts(asOf), ts(asOf), limit);
    }
    public void validateRange(Instant from, Instant to, Instant asOf, int limit) {
        if (from == null || to == null || asOf == null || from.isAfter(to) || Duration.between(from, to).compareTo(Duration.ofDays(366)) > 0
                || asOf.isAfter(clock.instant()) || to.isAfter(asOf) || limit < 1 || limit > 500)
            throw new IllegalArgumentException("Invalid history range: maximum 366 days and 500 records, no future times");
    }
    @Transactional
    public void saveRegime(CompositeRegimeContext context) {
        lock("COMPOSITE_REGIME");
        if (context.asOf().isAfter(clock.instant()) || context.inputs().historicalReplayEligible()) throw new IllegalArgumentException("Invalid snapshot time");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM market_regime_snapshot WHERE id=?", Integer.class, context.snapshotId()) > 0) return;
        String id = context.snapshotId();
        jdbc.update("INSERT INTO market_regime_snapshot VALUES (?,?,?,?,?,?)", id, ts(context.asOf()), ts(clock.instant()), context.market(),
                context.ruleVersion(), json.writeValueAsString(context));
        var runs = new LinkedHashSet<String>();
        for (var domain : context.inputs().environment().domains()) for (var metric : domain.metrics()) {
            if (metric.receivedAt() == null) continue;
            String collector = switch (metric.id()) { case "VIX" -> "FRED_VIX"; case "YIELD_10Y" -> "FRED_YIELD";
                case "BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H" -> "COINGECKO"; default -> "COINMETRICS"; };
            runs.add(findRun(collector, metric.receivedAt(), context.asOf()));
        }
        for (var provider : context.inputs().derivatives().providers()) if (provider.receivedAt() != null)
            runs.add(findRun(provider.provider(), provider.receivedAt(), context.asOf()));
        for (String run : runs) jdbc.update("INSERT INTO market_regime_collection VALUES (?,?)", id, run);
        jdbc.update("UPDATE market_collection_state SET last_attempt_at=?,last_success_at=?,last_status='SUCCESS' WHERE collector='COMPOSITE_REGIME'",
                ts(context.asOf()), ts(clock.instant()));
    }
    private String findRun(String collector, Instant received, Instant at) {
        var runs = jdbc.queryForList("SELECT id FROM market_collection_run WHERE collector=? AND received_at=? AND completed_at<=? AND status='SUCCESS' ORDER BY completed_at DESC LIMIT 1",
                String.class, collector, ts(received), ts(at));
        if (runs.isEmpty()) throw new IllegalStateException("Snapshot references unpersisted collection");
        return runs.getFirst();
    }
    public List<SnapshotSummary> snapshots(int limit) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Snapshot limit must be 1..100");
        return jdbc.query("SELECT id,evaluated_at,stored_at,market,rule_version FROM market_regime_snapshot ORDER BY evaluated_at DESC LIMIT ?",
                (r, i) -> new SnapshotSummary(r.getString(1), instant(r.getTimestamp(2)), instant(r.getTimestamp(3)), r.getString(4), r.getString(5)), limit);
    }
    public Optional<CompositeRegimeContext> snapshot(String id) {
        UUID.fromString(id);
        return jdbc.query("SELECT payload_json FROM market_regime_snapshot WHERE id=?",
                (r, i) -> json.readValue(r.getString(1), CompositeRegimeContext.class), id).stream().findFirst();
    }
    static Timestamp ts(Instant at) { return at == null ? null : Timestamp.from(at.truncatedTo(ChronoUnit.MICROS)); }
    private static Instant instant(Timestamp at) { return at == null ? null : at.toInstant(); }
    private static String hash(String input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
