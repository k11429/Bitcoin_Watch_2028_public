package com.bitcoinwatch.market.history;

import static com.bitcoinwatch.market.history.MarketHistoryStore.ts;

import com.bitcoinwatch.market.history.AnalysisPublication.Summary;
import com.bitcoinwatch.market.history.PublicationChangeEngine.Change;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

/** Per-account read cursor over immutable scheduled publications; no live analysis or source collection. */
@Service
public class MarketUpdatesService {
    public static final String MARKET = "BINANCE_SPOT:BTCUSDT";
    public static final int PAGE_SIZE = 10;
    private static final String COLUMNS = "id,evaluated_at,published_at,summary_text,quality,rule_version,market,schema_version,payload_bytes,payload_sha256";
    // This feed deliberately uses ascending ID for timestamp ties, independently of the older history list UI.
    private static final Comparator<Summary> ORDER = Comparator.comparing(Summary::evaluatedAt)
            .thenComparing(Summary::publishedAt).thenComparing(Summary::id);
    private final JdbcTemplate jdbc;
    private final AnalysisPublicationStore publications;
    private final PublicationChangeEngine engine;
    private final Clock clock;

    public MarketUpdatesService(JdbcTemplate jdbc, AnalysisPublicationStore publications,
            PublicationChangeEngine engine, Clock marketDataClock) {
        this.jdbc = jdbc; this.publications = publications; this.engine = engine; this.clock = marketDataClock;
    }

    public record Feed(String schemaVersion, String status, String market, Summary baseline, Summary latest,
            Summary through, int comparedPublications, boolean hasMore, List<Change> changes, List<String> notes) {
        public Feed { changes = List.copyOf(changes); notes = List.copyOf(notes); }
    }
    public record Ack(String publicationId, Instant acknowledgedAt, boolean advanced) { }
    private record Checkpoint(String publicationId, Instant acknowledgedAt) { }

    /** One repeatable-read snapshot fixes both the user's baseline and the upper publication boundary. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Feed feed(long userId) {
        if (userId <= 0) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        Instant now = clock.instant();
        var checkpoint = checkpoint(userId);
        var latest = jdbc.query("SELECT " + COLUMNS + """
                 FROM market_analysis_publication WHERE market=? AND kind=? AND evaluated_at<=? AND published_at<=?
                 ORDER BY evaluated_at DESC,published_at DESC,id DESC LIMIT 1
                """, this::summary, MARKET, AnalysisPublication.KIND, ts(now), ts(now)).stream().findFirst().orElse(null);
        if (checkpoint.isEmpty()) return result(latest == null ? "WAITING" : "BASELINE_REQUIRED", null, latest,
                null, 0, false, List.of(), List.of(latest == null ? "저장된 정기 판단 기록을 기다리고 있어요."
                        : "현재 기록을 확인 완료로 저장하면 다음 기록부터 달라진 내용을 보여드려요."));
        var baseline = eligible(checkpoint.get().publicationId(), now).orElse(null);
        if (baseline == null || latest == null || ORDER.compare(baseline, latest) > 0)
            return unavailable(baseline, latest);
        JsonNode before;
        try { before = body(baseline); }
        catch (DataRetrievalFailureException unavailable) { return unavailable(baseline, latest); }
        // Fetch one extra summary to expose pagination without loading an extra 2 MiB payload.
        var page = jdbc.query("SELECT " + COLUMNS + """
                 FROM market_analysis_publication WHERE market=? AND kind=? AND evaluated_at<=? AND published_at<=?
                   AND (evaluated_at,published_at,id)>(?,?,?)
                   AND (evaluated_at,published_at,id)<=(?,?,?)
                 ORDER BY evaluated_at ASC,published_at ASC,id ASC LIMIT ?
                """, this::summary, MARKET, AnalysisPublication.KIND, ts(now), ts(now),
                ts(baseline.evaluatedAt()), ts(baseline.publishedAt()), baseline.id(),
                ts(latest.evaluatedAt()), ts(latest.publishedAt()), latest.id(), PAGE_SIZE + 1);
        var changes = new ArrayList<Change>();
        var notes = new LinkedHashSet<String>();
        Summary through = baseline;
        int compared = 0;
        for (var next : page.subList(0, Math.min(PAGE_SIZE, page.size()))) {
            // Independently gate future publication time: evaluatedAt can precede an as-yet-unpublished row.
            if (next.evaluatedAt().isAfter(now) || next.publishedAt().isAfter(now))
                throw new DataRetrievalFailureException("Publication page contains unavailable evidence");
            JsonNode after = body(next);
            var comparison = engine.compare(before, after);
            changes.addAll(comparison.changes());
            notes.addAll(comparison.notes());
            before = after;
            through = next;
            compared++;
        }
        return result("READY", baseline, latest, through, compared, page.size() > PAGE_SIZE, changes, List.copyOf(notes));
    }

    /** A read lock on the owning user serializes first INSERTs and later ACKs without changing account data. */
    @Transactional
    public Ack acknowledge(long userId, String publicationId) {
        String id = canonicalId(publicationId);
        if (userId <= 0 || jdbc.queryForList("SELECT id FROM users WHERE id=? FOR UPDATE", Long.class, userId).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var target = byId(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (!MARKET.equals(target.market()) || eligible(id, now).isEmpty())
            throw new IllegalArgumentException("Unavailable market publication");
        body(target); // A corrupt or missing body can never become a new confirmed baseline.
        var prior = checkpoint(userId);
        if (prior.isPresent()) {
            var current = byId(prior.get().publicationId())
                    .orElseThrow(() -> new DataRetrievalFailureException("Stored checkpoint publication is missing"));
            if (ORDER.compare(target, current) <= 0)
                return new Ack(current.id(), prior.get().acknowledgedAt(), false);
            jdbc.update("UPDATE market_update_checkpoint SET last_publication_id=?,acknowledged_at=? WHERE user_id=? AND market=?",
                    target.id(), ts(now), userId, MARKET);
        } else {
            jdbc.update("INSERT INTO market_update_checkpoint(user_id,market,last_publication_id,acknowledged_at) VALUES (?,?,?,?)",
                    userId, MARKET, target.id(), ts(now));
        }
        return new Ack(target.id(), now, true);
    }

    private Optional<Checkpoint> checkpoint(long userId) {
        return jdbc.query("SELECT last_publication_id,acknowledged_at FROM market_update_checkpoint WHERE user_id=? AND market=?",
                (r, i) -> new Checkpoint(r.getString(1), r.getTimestamp(2).toInstant()), userId, MARKET).stream().findFirst();
    }
    private Optional<Summary> byId(String id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM market_analysis_publication WHERE id=?", this::summary, id).stream().findFirst();
    }
    private Optional<Summary> eligible(String id, Instant at) {
        return jdbc.query("SELECT " + COLUMNS + " FROM market_analysis_publication WHERE id=? AND market=? AND kind=? AND evaluated_at<=? AND published_at<=?",
                this::summary, id, MARKET, AnalysisPublication.KIND, ts(at), ts(at)).stream().findFirst();
    }
    private JsonNode body(Summary summary) {
        var body = publications.publication(summary.id())
                .orElseThrow(() -> new DataRetrievalFailureException("Stored publication is missing"));
        try {
            if (!body.isObject() || !summary.id().equals(body.path("id").asString())
                    || !summary.schemaVersion().equals(body.path("schemaVersion").asString())
                    || !MARKET.equals(body.path("market").asString())
                    || !AnalysisPublication.KIND.equals(body.path("kind").asString())
                    || !summary.evaluatedAt().equals(Instant.parse(body.path("evaluatedAt").asString()))
                    || !summary.publishedAt().equals(Instant.parse(body.path("publishedAt").asString())))
                throw new IllegalArgumentException("Publication header mismatch");
        } catch (RuntimeException invalid) {
            throw new DataRetrievalFailureException("Stored publication header is invalid");
        }
        return body;
    }
    private Feed unavailable(Summary baseline, Summary latest) {
        return result("BASELINE_UNAVAILABLE", baseline, latest, null, 0, false, List.of(),
                List.of("이전에 확인한 기준 기록을 검증할 수 없어 변화 비교를 보류해요. 최신 기록을 열어 확인한 후 기준을 다시 저장해 주세요."));
    }
    private Feed result(String status, Summary baseline, Summary latest, Summary through, int compared,
            boolean hasMore, List<Change> changes, List<String> notes) {
        return new Feed("market-updates-v1", status, MARKET, baseline, latest, through, compared, hasMore, changes, notes);
    }
    private Summary summary(ResultSet r, int row) throws SQLException {
        return new Summary(r.getString("id"), r.getTimestamp("evaluated_at").toInstant(), r.getTimestamp("published_at").toInstant(),
                r.getString("summary_text"), r.getString("quality"), r.getString("rule_version"), r.getString("market"),
                r.getString("schema_version"), r.getInt("payload_bytes"), r.getString("payload_sha256"));
    }
    private String canonicalId(String id) {
        if (id == null) throw new IllegalArgumentException("Publication ID is required");
        var uuid = UUID.fromString(id);
        if (!uuid.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException("Invalid publication ID");
        return uuid.toString();
    }
}
