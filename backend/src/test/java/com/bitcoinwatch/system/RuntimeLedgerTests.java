package com.bitcoinwatch.system;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

class RuntimeLedgerTests {
    static final Instant NOW = Instant.parse("2026-09-11T10:00:00Z");

    JdbcTemplate migratedDatabase() {
        var dataSource = new DriverManagerDataSource("jdbc:h2:mem:runtime-ledger-" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", "");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V14__create_application_runtime_ledger.sql")).execute(dataSource);
        return new JdbcTemplate(dataSource);
    }

    @Test void newStartClosesOnlyPreviousOpenEvidenceWithoutInventingStopTime() {
        var jdbc = migratedDatabase(); var store = new RuntimeLedgerStore(jdbc);
        String first = UUID.randomUUID().toString(), second = UUID.randomUUID().toString();
        store.open(first, NOW.minusSeconds(300));
        store.ready(first, NOW.minusSeconds(299));
        store.heartbeat(first, NOW.minusSeconds(120));
        store.open(second, NOW);
        var previous = jdbc.queryForMap("SELECT * FROM application_runtime_session WHERE id=?", first);
        assertThat(previous.get("state")).isEqualTo("INTERRUPTION_UNCONFIRMED");
        assertThat(previous.get("stopped_at")).isNull();
        Instant detected = jdbc.queryForObject("SELECT interruption_detected_at FROM application_runtime_session WHERE id=?",
                (result, row) -> result.getObject(1, java.time.OffsetDateTime.class).toInstant(), first);
        assertThat(detected).isEqualTo(NOW);
        assertThat(previous.get("interrupted_by_session_id")).isEqualTo(second);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_runtime_session", Integer.class)).isEqualTo(2);
        store.open(second, NOW);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM application_runtime_session", Integer.class)).isEqualTo(2);
    }

    @Test void gracefulStopAndStartupFailureAreStoredSeparately() {
        var jdbc = migratedDatabase(); var store = new RuntimeLedgerStore(jdbc);
        String ready = UUID.randomUUID().toString(), failed = UUID.randomUUID().toString();
        store.open(ready, NOW.minusSeconds(20)); store.ready(ready, NOW.minusSeconds(19)); store.stop(ready, NOW.minusSeconds(10), true);
        store.open(failed, NOW.minusSeconds(5)); store.stop(failed, NOW, false);
        assertThat(jdbc.queryForObject("SELECT state FROM application_runtime_session WHERE id=?", String.class, ready)).isEqualTo("STOPPED_GRACEFULLY");
        assertThat(jdbc.queryForObject("SELECT state FROM application_runtime_session WHERE id=?", String.class, failed)).isEqualTo("STARTUP_FAILED");
    }

    @Test void lifecycleRecordsReadyAndUsesReadyStateWhenStopping() {
        var store = mock(RuntimeLedgerStore.class);
        var scheduler = Executors.newSingleThreadScheduledExecutor();
        var ledger = new RuntimeLedger(store, Clock.fixed(NOW, ZoneOffset.UTC), scheduler);
        ledger.start(); ledger.applicationReady(); ledger.stop();
        verify(store).open(ledger.sessionId(), NOW);
        verify(store).ready(ledger.sessionId(), NOW);
        verify(store).stop(ledger.sessionId(), NOW, true);
        assertThat(ledger.isRunning()).isFalse();
    }

    @Test void reportDistinguishesUnconfirmedAndRecordedStopIntervals() {
        String first = UUID.randomUUID().toString(), second = UUID.randomUUID().toString(), third = UUID.randomUUID().toString();
        var rows = List.of(
                new RuntimeHistoryService.StoredSession(first, NOW.minusSeconds(36_000), NOW.minusSeconds(35_990), NOW.minusSeconds(28_800), null,
                        NOW.minusSeconds(25_200), second, "INTERRUPTION_UNCONFIRMED"),
                new RuntimeHistoryService.StoredSession(second, NOW.minusSeconds(25_200), NOW.minusSeconds(25_190), NOW.minusSeconds(21_600),
                        NOW.minusSeconds(18_000), null, null, "STOPPED_GRACEFULLY"),
                new RuntimeHistoryService.StoredSession(third, NOW.minusSeconds(14_400), NOW.minusSeconds(14_390), NOW.minusSeconds(60), null, null, null, "READY"));
        var report = RuntimeHistoryService.summarize(NOW.minusSeconds(86_400), NOW, 24, rows, third, false);
        assertThat(report.sessions()).extracting(RuntimeHistoryService.Session::id).containsExactly(third, second, first);
        assertThat(report.sessions().getFirst().current()).isTrue();
        assertThat(report.gaps()).extracting(RuntimeHistoryService.ContinuityGap::kind)
                .containsExactly("GRACEFUL_STOP_INTERVAL", "UNCONFIRMED_INTERRUPTION");
        assertThat(report.gaps()).extracting(RuntimeHistoryService.ContinuityGap::seconds).containsExactly(3_600L, 3_600L);
    }

    @Test void reportRejectsContradictoryEvidenceAndUnsupportedWindow() {
        String id = UUID.randomUUID().toString();
        var invalid = new RuntimeHistoryService.StoredSession(id, NOW.minusSeconds(60), null, NOW.minusSeconds(30), null, null, null, "READY");
        assertThatThrownBy(() -> RuntimeHistoryService.summarize(NOW.minusSeconds(86_400), NOW, 24, List.of(invalid), id, false))
                .isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
        var missingNextSession = new RuntimeHistoryService.StoredSession(id, NOW.minusSeconds(120), NOW.minusSeconds(119),
                NOW.minusSeconds(90), null, NOW.minusSeconds(60), UUID.randomUUID().toString(), "INTERRUPTION_UNCONFIRMED");
        assertThatThrownBy(() -> RuntimeHistoryService.summarize(NOW.minusSeconds(86_400), NOW, 24,
                List.of(missingNextSession), null, false))
                .isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
        assertThatThrownBy(() -> RuntimeHistoryService.summarize(NOW.minusSeconds(86_400), NOW, 168, List.of(), id, false))
                .isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
        assertThatThrownBy(() -> RuntimeHistoryService.summarize(NOW.minusSeconds(259_200), NOW, 72, List.of(), id, false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
