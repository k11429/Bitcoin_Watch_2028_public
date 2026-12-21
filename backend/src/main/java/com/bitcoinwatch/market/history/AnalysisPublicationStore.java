package com.bitcoinwatch.market.history;

import static com.bitcoinwatch.market.history.MarketHistoryStore.ts;
import com.bitcoinwatch.analysis.PriceBar;
import com.bitcoinwatch.analysis.structure.SupportResistanceEvent;
import com.bitcoinwatch.analysis.structure.SupportResistanceEventEngine;
import com.bitcoinwatch.market.candle.CandleTimeframe;
import com.bitcoinwatch.market.history.AnalysisPublication.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.DeserializationFeature;

@Service
public class AnalysisPublicationStore {
    public static final int MAX_PAYLOAD_BYTES = 2 * 1024 * 1024;
    public static final long CAPTURE_SLOT_SECONDS = 300;
    private static final String SUMMARY_COLUMNS = "id,evaluated_at,published_at,summary_text,quality,rule_version,market,schema_version,payload_bytes,payload_sha256";
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ObjectReader exactJson;
    private final Clock clock;
    private final MarketHistoryStore history;

    public AnalysisPublicationStore(JdbcTemplate jdbc, ObjectMapper json, Clock marketDataClock, MarketHistoryStore history) {
        this.jdbc = jdbc; this.json = json; this.clock = marketDataClock; this.history = history;
        this.exactJson = json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    }

    /** Call inside the assembler transaction before taking its evaluation time and reading inputs. */
    public void acquirePublicationLock() {
        if (jdbc.queryForList("SELECT singleton_id FROM market_analysis_publication_state WHERE singleton_id=1 FOR UPDATE", Integer.class).size() != 1)
            throw new IllegalStateException("Publication lock is unavailable");
    }
    public Optional<Summary> findInSlot(String market, Instant at) {
        return jdbc.query("SELECT " + SUMMARY_COLUMNS + " FROM market_analysis_publication WHERE kind=? AND market=? AND capture_slot=? ORDER BY evaluated_at DESC,published_at DESC,id LIMIT 1",
                this::summary, AnalysisPublication.KIND, market, ts(slot(at))).stream().findFirst();
    }

    public CandleVersion candleVersion(String timeframe, Long candleId, PriceBar bar, Instant closeTime, boolean closed, Instant receivedAt) {
        String version = hash(json.writeValueAsString(new CandleContent(timeframe, candleId, bar, closeTime, closed, receivedAt)));
        return new CandleVersion(version, timeframe, candleId, bar, closeTime, closed, receivedAt);
    }
    private record CandleContent(String timeframe, Long candleId, PriceBar bar, Instant closeTime, boolean closed, Instant receivedAt) { }

    @Transactional
    public Summary save(Draft draft) {
        acquirePublicationLock();
        Instant evaluated = draft.regime().asOf();
        if (evaluated == null || evaluated.isAfter(clock.instant()) || draft.regime().inputs().historicalReplayEligible()
                || draft.dynamics().appliedToRegime() || !evaluated.equals(draft.dynamics().asOf())
                || !evaluated.equals(draft.regime().inputs().capturedAt()) || !evaluated.equals(draft.regime().inputs().trend().asOf())
                || !evaluated.equals(draft.regime().inputs().derivatives().asOf()) || !evaluated.equals(draft.regime().inputs().environment().asOf()))
            throw new IllegalArgumentException("Publication inputs must share an available evaluation time");
        Map<String, String> rules = ruleVersions(draft);
        String configuration = "sha256:" + hash(json.writeValueAsString(List.of(draft.settings(), rules)));
        String id = UUID.nameUUIDFromBytes(json.writeValueAsString(List.of(AnalysisPublication.KIND,
                draft.regime().market(), slot(evaluated).toString(), configuration)).getBytes(StandardCharsets.UTF_8)).toString();
        String draftHash = hash(json.writeValueAsString(draft));
        var prior = jdbc.queryForList("SELECT draft_sha256 FROM market_analysis_publication WHERE id=?", String.class, id);
        if (!prior.isEmpty()) {
            if (!prior.getFirst().equals(draftHash)) throw new IllegalStateException("Publication identity has conflicting input; original retained");
            publication(id).orElseThrow(() -> new org.springframework.dao.DataRetrievalFailureException("Stored publication is missing"));
            return jdbc.queryForObject("SELECT " + SUMMARY_COLUMNS + " FROM market_analysis_publication WHERE id=?", this::summary, id);
        }

        // The existing snapshot and its run links join this transaction; every later failure rolls them back too.
        history.saveRegime(draft.regime());
        String regimePayload = jdbc.queryForObject("SELECT payload_json FROM market_regime_snapshot WHERE id=?", String.class, draft.regime().snapshotId());
        if (!exactJson.readTree(regimePayload).equals(exactJson.readTree(json.writeValueAsString(draft.regime()))))
            throw new IllegalStateException("Regime snapshot identity has conflicting input");
        var runs = jdbc.queryForList("SELECT run_id FROM market_regime_collection WHERE snapshot_id=? ORDER BY run_id", String.class, draft.regime().snapshotId());
        var observations = new TreeSet<>(draft.evidenceObservationIds());
        for (var metric : draft.dynamics().metrics()) {
            metric.changes().forEach(change -> observations.addAll(change.evidenceIds()));
            if (metric.path() != null) observations.addAll(metric.path().evidenceIds());
        }
        for (String run : runs) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM market_collection_run WHERE id=? AND status='SUCCESS' AND completed_at<=? AND received_at<=?",
                    Integer.class, run, ts(evaluated), ts(evaluated)) != 1)
                throw new IllegalStateException("Publication references an unavailable collection");
            if (jdbc.queryForObject("""
                    SELECT COUNT(*) FROM market_collection_observation co
                    JOIN market_collection_run cr ON cr.id=co.run_id
                    JOIN market_observation_version o ON o.id=co.observation_id
                    WHERE co.run_id=? AND (o.first_received_at>cr.received_at OR o.period_end>cr.received_at OR o.published_at>?)
                    """, Integer.class, run, ts(evaluated)) > 0)
                throw new IllegalStateException("Collection references an observation received later than its source");
        }
        retainCalculationObservations(draft, observations);
        List<MarketHistoryStore.ObservationVersion> versions = new ArrayList<>();
        for (String observation : observations) {
            UUID.fromString(observation);
            var found = jdbc.query("SELECT * FROM market_observation_version WHERE id=? AND period_end<=? AND first_received_at<=? AND (published_at IS NULL OR published_at<=?)",
                    this::observation, observation, ts(evaluated), ts(evaluated), ts(evaluated));
            if (found.size() != 1) throw new IllegalStateException("Publication references an unavailable observation");
            versions.add(found.getFirst());
        }
        validateDerivativeSnapshots(draft, versions);
        validateCandles(draft);
        validateZones(draft);
        Instant published = clock.instant().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (published.isBefore(evaluated)) throw new IllegalStateException("Publication clock moved backwards");
        var notes = new ArrayList<>(draft.notes());
        notes.add("원천 수집 전체 이력은 collectionRunIds가 참조하는 기존 불변 관측 관계에 보존합니다. 이 본문은 실제 변화 계산 조회 이력, 환경 현재값·활동 계산 최대 14개 관측, 파생 원본 입력을 동결합니다. 현재값이 없는 보류 항목은 원천 수집 참조만 남기며 값을 추정하지 않습니다.");
        var publication = new AnalysisPublication(id, AnalysisPublication.SCHEMA_VERSION, AnalysisPublication.KIND,
                evaluated, published, draft.regime().market(), draft.regime().snapshotId(), configuration, rules,
                draft.regime(), draft.dynamics(), new Inputs(draft.candles(), draft.zoneEvents(), List.copyOf(runs),
                List.copyOf(observations), List.copyOf(versions), draft.derivativesSnapshots()), draft.settings(), List.copyOf(notes));
        String payload = json.writeValueAsString(publication);
        int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_PAYLOAD_BYTES) throw new IllegalArgumentException("Publication exceeds 2 MiB; no evidence was truncated");
        String payloadHash = hash(payload);
        jdbc.update("""
                INSERT INTO market_analysis_publication
                (id,schema_version,kind,evaluated_at,published_at,capture_slot,market,snapshot_id,configuration_version,
                 rule_version,summary_text,quality,draft_sha256,payload_sha256,payload_bytes,payload_json)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, publication.schemaVersion(), publication.kind(), ts(evaluated), ts(published), ts(slot(evaluated)),
                publication.market(), publication.snapshotId(), configuration, draft.regime().ruleVersion(), draft.regime().summary(),
                draft.regime().quality(), draftHash, payloadHash, bytes, payload);
        for (String run : runs) jdbc.update("INSERT INTO market_analysis_publication_collection VALUES (?,?)", id, run);
        for (String observation : observations) jdbc.update("INSERT INTO market_analysis_publication_observation VALUES (?,?)", id, observation);
        for (var candle : draft.candles()) jdbc.update("INSERT INTO market_analysis_publication_candle VALUES (?,?,?)", id, candle.versionId(), candle.candleId());
        for (String event : draft.zoneEvents().stream().flatMap(ledger -> ledger.events().stream()).map(SupportResistanceEvent::id).distinct().toList())
            jdbc.update("INSERT INTO market_analysis_publication_zone_event VALUES (?,?)", id, event);
        return jdbc.queryForObject("SELECT " + SUMMARY_COLUMNS + " FROM market_analysis_publication WHERE id=?", this::summary, id);
    }

    /** Full CSV history remains in the immutable V5 run graph; copy only the inputs inspected by these rules. */
    private void retainCalculationObservations(Draft draft, TreeSet<String> observations) {
        for (var provider : draft.regime().inputs().derivatives().providers()) if (provider.receivedAt() != null) {
            observations.addAll(jdbc.queryForList("""
                    SELECT co.observation_id FROM market_collection_observation co
                    JOIN market_collection_run cr ON cr.id=co.run_id
                    JOIN market_regime_collection rc ON rc.run_id=cr.id
                    WHERE rc.snapshot_id=? AND cr.collector=? AND cr.received_at=?
                    """, String.class, draft.regime().snapshotId(), provider.provider(), ts(provider.receivedAt())));
        }
        for (var domain : draft.regime().inputs().environment().domains()) for (var metric : domain.metrics()) {
            if (metric.receivedAt() == null || metric.value() == null) continue;
            if (metric.periodStart() == null || metric.periodEnd() == null)
                throw new IllegalStateException("Environment current value has no persisted observation period");
            String collector = switch (metric.id()) {
                case "VIX" -> "FRED_VIX";
                case "YIELD_10Y" -> "FRED_YIELD";
                case "BTC_DOMINANCE", "ETH_DOMINANCE", "MARKET_CAP", "VOLUME_24H" -> "COINGECKO";
                default -> "COINMETRICS";
            };
            int required = List.of("ACTIVE_ADDRESSES", "TRANSACTIONS").contains(metric.id()) ? 14 : 1;
            // metric.source is a display/reference link, not the collection's data endpoint.
            // Bind by the exact immutable run and provider/metric; preserve its source metadata unchanged.
            var sourceDefinitions = jdbc.queryForList("""
                    SELECT DISTINCT o.source,o.unit,o.definition_version,o.basis FROM market_observation_version o
                    JOIN market_collection_observation co ON co.observation_id=o.id
                    JOIN market_collection_run cr ON cr.id=co.run_id
                    JOIN market_regime_collection rc ON rc.run_id=cr.id
                    WHERE rc.snapshot_id=? AND cr.collector=? AND cr.received_at=?
                      AND o.provider=? AND o.metric=? AND o.period_end<=?
                    """, draft.regime().snapshotId(), collector, ts(metric.receivedAt()), metric.provider(), metric.id(), ts(metric.periodEnd()));
            if (sourceDefinitions.size() != 1)
                throw new IllegalStateException("Environment collection has missing or conflicting source definitions");
            var retained = jdbc.query("""
                    SELECT o.* FROM market_observation_version o
                    JOIN market_collection_observation co ON co.observation_id=o.id
                    JOIN market_collection_run cr ON cr.id=co.run_id
                    JOIN market_regime_collection rc ON rc.run_id=cr.id
                    WHERE rc.snapshot_id=? AND cr.collector=? AND cr.received_at=?
                      AND o.provider=? AND o.metric=? AND o.period_end<=?
                    ORDER BY o.period_end DESC,o.period_start DESC,o.id LIMIT ?
                    """, this::observation, draft.regime().snapshotId(), collector, ts(metric.receivedAt()),
                    metric.provider(), metric.id(), ts(metric.periodEnd()), required);
            if (retained.isEmpty() || !ts(retained.getFirst().start()).equals(ts(metric.periodStart()))
                    || !ts(retained.getFirst().end()).equals(ts(metric.periodEnd()))
                    || retained.getFirst().value().compareTo(metric.value()) != 0)
                throw new IllegalStateException("Environment current input disagrees with its persisted collection");
            retained.forEach(observation -> observations.add(observation.id()));
        }
    }

    private void validateDerivativeSnapshots(Draft draft, List<MarketHistoryStore.ObservationVersion> versions) {
        var expected = new TreeSet<String>();
        for (var provider : draft.regime().inputs().derivatives().providers()) {
            if (provider.receivedAt() == null) continue;
            expected.add(provider.provider());
            var snapshot = draft.derivativesSnapshots().get(provider.provider());
            if (snapshot == null || !snapshot.provider().equals(provider.provider()) || !snapshot.receivedAt().equals(provider.receivedAt())
                    || !java.util.Objects.equals(snapshot.source(), provider.source())
                    || !java.util.Objects.equals(snapshot.openInterestBasis(), provider.openInterestBasis())
                    || snapshot.receivedAt().isAfter(draft.regime().asOf())
                    || snapshot.fundingSchedules().stream().anyMatch(schedule -> schedule.receivedAt().isAfter(snapshot.receivedAt())))
                throw new IllegalStateException("Publication requires the exact retained derivatives source metadata");
            var linkedIds = new TreeSet<>(jdbc.queryForList("""
                    SELECT co.observation_id FROM market_collection_observation co
                    JOIN market_collection_run cr ON cr.id=co.run_id
                    JOIN market_regime_collection rc ON rc.run_id=cr.id
                    WHERE rc.snapshot_id=? AND cr.collector=? AND cr.received_at=?
                    """, String.class, draft.regime().snapshotId(), provider.provider(), ts(provider.receivedAt())));
            var sourceVersions = versions.stream().filter(version -> linkedIds.contains(version.id())).toList();
            for (var point : HistoryBatchMapper.derivatives(snapshot)) {
                boolean retained = sourceVersions.stream().anyMatch(version -> version.provider().equals(point.provider())
                        && version.metric().equals(point.metric()) && version.market().equals(point.market()) && version.unit().equals(point.unit())
                        && version.definitionVersion().equals(point.definitionVersion()) && version.basis().equals(point.basis())
                        && version.source().equals(point.source()) && ts(version.start()).equals(ts(point.start()))
                        && ts(version.end()).equals(ts(point.end())) && version.value().compareTo(point.value()) == 0);
                if (!retained) throw new IllegalStateException("Retained derivatives input disagrees with its persisted collection");
            }
        }
        if (!expected.equals(draft.derivativesSnapshots().keySet()))
            throw new IllegalArgumentException("Publication contains unrelated derivatives source metadata");
    }

    private void validateCandles(Draft draft) {
        var identities = new LinkedHashSet<Long>();
        String[] market = draft.regime().market().split(":", 2);
        if (market.length != 2) throw new IllegalArgumentException("Invalid publication market");
        for (var candle : draft.candles()) {
            if (candle.candleId() == null || !identities.add(candle.candleId()) || candle.bar() == null || candle.receivedAt() == null
                    || candle.receivedAt().isAfter(draft.regime().asOf()) || candle.bar().openTime().isAfter(draft.regime().asOf())
                    || candle.closed() && candle.closeTime().isAfter(draft.regime().asOf())
                    || !candleVersion(candle.timeframe(), candle.candleId(), candle.bar(), candle.closeTime(), candle.closed(), candle.receivedAt()).versionId().equals(candle.versionId()))
                throw new IllegalArgumentException("Invalid publication candle version");
            String timeframe = CandleTimeframe.fromCode(candle.timeframe()).name();
            int matches = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM market_candles WHERE id=? AND provider=? AND symbol=? AND timeframe=?
                      AND open_time=? AND close_time=? AND open_price=? AND high_price=? AND low_price=? AND close_price=?
                      AND base_volume=? AND closed=? AND received_at=?
                    """, Integer.class, candle.candleId(), market[0], market[1], timeframe, ts(candle.bar().openTime()), ts(candle.closeTime()),
                    candle.bar().open(), candle.bar().high(), candle.bar().low(), candle.bar().close(), candle.bar().volume(), candle.closed(), ts(candle.receivedAt()));
            if (matches != 1) throw new IllegalStateException("Publication references an unpersisted candle version");
        }
    }
    private void validateZones(Draft draft) {
        var scopes = new LinkedHashSet<String>();
        for (var ledger : draft.zoneEvents()) {
            if (!scopes.add(ledger.scope()) || ledger.ledgerEvaluatedAt() != null && ledger.ledgerEvaluatedAt().isAfter(draft.regime().asOf()))
                throw new IllegalArgumentException("Invalid publication Zone ledger time or scope");
            var watermarks = jdbc.query("SELECT evaluated_at FROM market_zone_event_scope WHERE scope_key=?",
                    (r, i) -> instant(r.getTimestamp(1)), ledger.scope());
            boolean futureHeld = watermarks.size() == 1 && after(watermarks.getFirst(), draft.regime().asOf())
                    && ledger.ledgerEvaluatedAt() == null && ledger.events().isEmpty() && "NOT_EVALUATED".equals(ledger.status());
            if (watermarks.size() != 1 || !futureHeld && !java.util.Objects.equals(ts(watermarks.getFirst()), ts(ledger.ledgerEvaluatedAt())))
                throw new IllegalStateException("Publication Zone ledger watermark does not match its persisted scope");
            for (var event : ledger.events()) {
                if (ledger.ledgerEvaluatedAt() == null || after(event.firstDetectedAt(), draft.regime().asOf())
                        || after(event.evidenceAvailableAt(), draft.regime().asOf()) || after(event.evaluatedThrough(), draft.regime().asOf())
                        || after(event.occurredAt(), draft.regime().asOf()) || after(event.confirmedAt(), draft.regime().asOf())
                        || after(event.invalidatedAt(), draft.regime().asOf()) || after(event.expiredAt(), draft.regime().asOf()))
                    throw new IllegalArgumentException("Publication references a future Zone event");
                var stored = jdbc.queryForList("SELECT payload_json FROM market_zone_event WHERE id=? AND scope_key=?", String.class, event.id(), ledger.scope());
                if (stored.size() != 1 || !exactJson.readTree(stored.getFirst()).equals(exactJson.readTree(json.writeValueAsString(event))))
                    throw new IllegalStateException("Publication references an unpersisted Zone event version");
            }
        }
    }
    private Map<String, String> ruleVersions(Draft draft) {
        var versions = new TreeMap<String, String>();
        versions.put("publicationInputs", "captured-evidence-v1");
        versions.put("compositeRegime", draft.regime().ruleVersion());
        versions.put("trend", draft.regime().inputs().trend().ruleVersion());
        versions.put("derivatives", draft.regime().inputs().derivatives().ruleVersion());
        versions.put("fundingInterval", com.bitcoinwatch.market.derivatives.FundingIntervalPolicy.VERSION);
        versions.put("environment", draft.regime().inputs().environment().ruleVersion());
        versions.put("indicatorDynamics", draft.dynamics().ruleVersion());
        versions.put("indicatorPath", draft.dynamics().metrics().stream().filter(metric -> metric.path() != null)
                .map(metric -> metric.path().policyVersion()).distinct().sorted().reduce((a,b) -> a + "," + b).orElse(IndicatorPathEngine.VERSION));
        versions.put("zoneEvents", draft.zoneEvents().stream().flatMap(ledger -> ledger.events().stream()).map(SupportResistanceEvent::ruleVersion)
                .distinct().sorted().reduce((a,b) -> a + "," + b).orElse(SupportResistanceEventEngine.RULE_VERSION));
        return java.util.Collections.unmodifiableMap(versions);
    }
    public List<Summary> publications(int limit) {
        return publications(limit, null);
    }
    public List<Summary> publications(int limit, String before) {
        if (limit < 1 || limit > 100) throw new IllegalArgumentException("Publication limit must be 1..100");
        if (before != null) {
            validateId(before);
            var anchors = jdbc.query("SELECT " + SUMMARY_COLUMNS + " FROM market_analysis_publication WHERE id=?", this::summary, before);
            if (anchors.isEmpty()) throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
            var anchor = anchors.getFirst();
            return jdbc.query("SELECT " + SUMMARY_COLUMNS + """
                     FROM market_analysis_publication
                    WHERE evaluated_at<? OR (evaluated_at=? AND published_at<?) OR (evaluated_at=? AND published_at=? AND id>?)
                    ORDER BY evaluated_at DESC,published_at DESC,id LIMIT ?
                    """, this::summary, ts(anchor.evaluatedAt()), ts(anchor.evaluatedAt()), ts(anchor.publishedAt()),
                    ts(anchor.evaluatedAt()), ts(anchor.publishedAt()), anchor.id(), limit);
        }
        return jdbc.query("SELECT " + SUMMARY_COLUMNS + " FROM market_analysis_publication ORDER BY evaluated_at DESC,published_at DESC,id LIMIT ?", this::summary, limit);
    }
    /** Deliberately JsonNode, not a current DTO: no new defaults, labels, rules, or rewrites on read. */
    public Optional<JsonNode> publication(String id) {
        validateId(id);
        return jdbc.query("SELECT payload_json,payload_sha256,payload_bytes FROM market_analysis_publication WHERE id=?", (r, i) -> {
            String payload = r.getString(1);
            if (payload.getBytes(StandardCharsets.UTF_8).length != r.getInt(3) || !hash(payload).equals(r.getString(2)))
                throw new org.springframework.dao.DataRetrievalFailureException("Stored publication integrity check failed");
            try { return exactJson.readTree(payload); }
            catch (RuntimeException failure) { throw new org.springframework.dao.DataRetrievalFailureException("Stored publication is unreadable"); }
        }, id).stream().findFirst();
    }
    private Summary summary(ResultSet r, int row) throws SQLException {
        return new Summary(r.getString("id"), instant(r.getTimestamp("evaluated_at")), instant(r.getTimestamp("published_at")),
                r.getString("summary_text"), r.getString("quality"), r.getString("rule_version"), r.getString("market"),
                r.getString("schema_version"), r.getInt("payload_bytes"), r.getString("payload_sha256"));
    }
    private MarketHistoryStore.ObservationVersion observation(ResultSet r, int row) throws SQLException {
        return new MarketHistoryStore.ObservationVersion(r.getString("id"), r.getInt("revision"), r.getString("provider"), r.getString("metric"),
                r.getString("market"), r.getString("unit"), r.getString("definition_version"), r.getString("basis"), r.getString("source"),
                instant(r.getTimestamp("period_start")), instant(r.getTimestamp("period_end")), new BigDecimal(r.getString("value_text")),
                instant(r.getTimestamp("first_received_at")), instant(r.getTimestamp("published_at")));
    }
    private static Instant slot(Instant at) { return Instant.ofEpochSecond(Math.floorDiv(at.getEpochSecond(), CAPTURE_SLOT_SECONDS) * CAPTURE_SLOT_SECONDS); }
    private static boolean after(Instant value, Instant at) { return value != null && value.isAfter(at); }
    private static void validateId(String id) {
        if (!UUID.fromString(id).toString().equalsIgnoreCase(id)) throw new IllegalArgumentException("Invalid publication ID");
    }
    private static Instant instant(Timestamp at) { return at == null ? null : at.toInstant(); }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
