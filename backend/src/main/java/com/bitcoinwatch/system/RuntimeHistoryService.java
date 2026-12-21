package com.bitcoinwatch.system;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RuntimeHistoryService {
    static final int MAX_SESSIONS = 500;
    private static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
    private final JdbcTemplate jdbc;
    private final RuntimeLedger ledger;
    private final Clock clock;

    @Autowired
    public RuntimeHistoryService(JdbcTemplate jdbc, RuntimeLedger ledger) {
        this(jdbc, ledger, Clock.systemUTC());
    }

    RuntimeHistoryService(JdbcTemplate jdbc, RuntimeLedger ledger, Clock clock) {
        this.jdbc = jdbc; this.ledger = ledger; this.clock = clock;
    }

    record StoredSession(String id, Instant startedAt, Instant readyAt, Instant lastHeartbeatAt, Instant stoppedAt,
            Instant interruptionDetectedAt, String interruptedBySessionId, String state) { }
    public record Session(String id, Instant startedAt, Instant readyAt, Instant lastHeartbeatAt, Instant stoppedAt,
            Instant interruptionDetectedAt, String state, boolean current) { }
    public record ContinuityGap(String kind, Instant from, Instant to, long seconds,
            String previousSessionId, String nextSessionId) { }
    public record Report(String version, Instant from, Instant asOf, int windowHours, int heartbeatSeconds,
            boolean runtimeStorageError, List<Session> sessions, List<ContinuityGap> gaps, List<String> notes) { }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 5)
    public Report report(int windowHours) {
        validateWindow(windowHours);
        Instant asOf = clock.instant().truncatedTo(ChronoUnit.MICROS);
        Instant from = asOf.minus(Duration.ofHours(windowHours));
        var sessions = jdbc.query(connection -> {
            var statement = connection.prepareStatement("""
                    SELECT id,started_at,ready_at,last_heartbeat_at,stopped_at,interruption_detected_at,
                           interrupted_by_session_id,state
                      FROM application_runtime_session
                     WHERE application_name=? AND started_at<?
                       AND (started_at>=? OR last_heartbeat_at>=? OR stopped_at>=? OR interruption_detected_at>=?)
                     ORDER BY started_at,id
                    """);
            statement.setString(1, RuntimeLedgerStore.APPLICATION_NAME);
            statement.setTimestamp(2, java.sql.Timestamp.from(asOf));
            for (int i = 3; i <= 6; i++) statement.setTimestamp(i, java.sql.Timestamp.from(from));
            statement.setMaxRows(MAX_SESSIONS + 1); statement.setQueryTimeout(5); return statement;
        }, (r, i) -> new StoredSession(r.getString(1), instant(r, 2), instant(r, 3), instant(r, 4), instant(r, 5),
                instant(r, 6), r.getString(7), r.getString(8)));
        if (sessions.size() > MAX_SESSIONS) throw new DataRetrievalFailureException("Runtime history range exceeds limit");
        return summarize(from, asOf, windowHours, sessions, ledger.sessionId(), ledger.storageError());
    }

    static Report summarize(Instant from, Instant asOf, int windowHours, List<StoredSession> stored,
            String currentSessionId, boolean runtimeStorageError) {
        validateWindow(windowHours);
        if (!from.plus(Duration.ofHours(windowHours)).equals(asOf))
            throw new DataRetrievalFailureException("Invalid runtime history window");
        var ordered = stored.stream().sorted(Comparator.comparing(StoredSession::startedAt).thenComparing(StoredSession::id)).toList();
        for (var session : ordered) validate(session, asOf);
        if (ordered.stream().map(StoredSession::id).distinct().count() != ordered.size())
            throw new DataRetrievalFailureException("Duplicate runtime session");
        Map<String, StoredSession> byId = ordered.stream().collect(Collectors.toMap(StoredSession::id, Function.identity()));
        for (var session : ordered) if (session.state().equals("INTERRUPTION_UNCONFIRMED")) {
            var detectingSession = byId.get(session.interruptedBySessionId());
            if (detectingSession == null || !detectingSession.startedAt().equals(session.interruptionDetectedAt()))
                throw new DataRetrievalFailureException("Runtime interruption has no matching next session");
        }
        var gaps = new ArrayList<ContinuityGap>();
        for (int index = 0; index < ordered.size(); index++) {
            var previous = ordered.get(index);
            StoredSession next = null;
            Instant gapFrom = null;
            String kind = null;
            if (previous.state().equals("INTERRUPTION_UNCONFIRMED")) {
                next = byId.get(previous.interruptedBySessionId());
                gapFrom = previous.lastHeartbeatAt(); kind = "UNCONFIRMED_INTERRUPTION";
            } else if (previous.state().equals("STOPPED_GRACEFULLY") || previous.state().equals("STARTUP_FAILED")) {
                gapFrom = previous.stoppedAt();
                for (int candidate = index + 1; candidate < ordered.size(); candidate++) {
                    if (!ordered.get(candidate).startedAt().isBefore(gapFrom)) { next = ordered.get(candidate); break; }
                }
                kind = previous.state().equals("STOPPED_GRACEFULLY") ? "GRACEFUL_STOP_INTERVAL" : "STARTUP_FAILURE_INTERVAL";
            }
            if (next != null && gapFrom != null && next.startedAt().isAfter(gapFrom)
                    && next.startedAt().isAfter(from) && gapFrom.isBefore(asOf))
                gaps.add(new ContinuityGap(kind, gapFrom, next.startedAt(), Duration.between(gapFrom, next.startedAt()).toSeconds(),
                        previous.id(), next.id()));
        }
        var sessions = ordered.reversed().stream().map(s -> new Session(s.id(), s.startedAt(), s.readyAt(), s.lastHeartbeatAt(),
                s.stoppedAt(), s.interruptionDetectedAt(), s.state(), s.id().equals(currentSessionId))).toList();
        return new Report("runtime-history-v1", from, asOf, windowHours, RuntimeLedger.HEARTBEAT_SECONDS,
                runtimeStorageError, sessions, List.copyOf(gaps.reversed()), List.of(
                "이 장부는 V14 적용 뒤의 API 프로세스 시작·준비·1분 생존 확인·종료 기록만 보여줘요. 이전 중단은 소급 생성하지 않아요.",
                "정상 종료는 종료 절차가 DB에 기록된 경우만 뜻해요. 원인 미확인 중단은 마지막 생존 확인과 다음 시작 사이의 관측 공백이며 정확한 장애 시작·복구 시간은 아니에요.",
                "원천 조회 실패·저장 실패·캔들 누락은 지표 수집 이력과 복구 상태에서 별도로 확인해야 해요. 이 장부만으로 데이터 완전성이나 가동률을 계산하지 않아요."));
    }

    private static void validate(StoredSession value, Instant asOf) {
        if (value.id() == null || !UUID.matcher(value.id()).matches() || value.startedAt() == null
                || value.lastHeartbeatAt() == null || value.startedAt().isAfter(value.lastHeartbeatAt())
                || value.startedAt().isAfter(asOf) || value.lastHeartbeatAt().isAfter(asOf)
                || !List.of("STARTING", "READY", "STOPPED_GRACEFULLY", "STARTUP_FAILED", "INTERRUPTION_UNCONFIRMED").contains(value.state()))
            throw new DataRetrievalFailureException("Invalid runtime session evidence");
        if (value.readyAt() != null && (value.readyAt().isBefore(value.startedAt()) || value.readyAt().isAfter(asOf)))
            throw new DataRetrievalFailureException("Invalid runtime ready time");
        if (value.stoppedAt() != null && (value.stoppedAt().isBefore(value.startedAt()) || value.stoppedAt().isAfter(asOf)))
            throw new DataRetrievalFailureException("Invalid runtime stop time");
        if (value.interruptionDetectedAt() != null && (value.interruptionDetectedAt().isBefore(value.lastHeartbeatAt()) || value.interruptionDetectedAt().isAfter(asOf)))
            throw new DataRetrievalFailureException("Invalid runtime interruption time");
        boolean validState = switch (value.state()) {
            case "STARTING" -> value.readyAt() == null && value.stoppedAt() == null && value.interruptionDetectedAt() == null && value.interruptedBySessionId() == null;
            case "READY" -> value.readyAt() != null && value.stoppedAt() == null && value.interruptionDetectedAt() == null && value.interruptedBySessionId() == null;
            case "STOPPED_GRACEFULLY", "STARTUP_FAILED" -> value.stoppedAt() != null && value.interruptionDetectedAt() == null && value.interruptedBySessionId() == null;
            case "INTERRUPTION_UNCONFIRMED" -> value.stoppedAt() == null && value.interruptionDetectedAt() != null && value.interruptedBySessionId() != null;
            default -> false;
        };
        if (!validState) throw new DataRetrievalFailureException("Runtime state does not match evidence");
    }

    private static Instant instant(java.sql.ResultSet result, int column) throws java.sql.SQLException {
        var value = result.getTimestamp(column); return value == null ? null : value.toInstant();
    }
    private static void validateWindow(int hours) {
        if (hours != 24 && hours != 168) throw new IllegalArgumentException("Only 24-hour and 7-day runtime windows are supported");
    }
}
