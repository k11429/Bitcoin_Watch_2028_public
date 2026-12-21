package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:publication-capture-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class AnalysisPublicationCaptureTests {
    @Autowired AnalysisPublicationService service;
    @MockitoSpyBean AnalysisPublicationStore store;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean(name = "marketDataClock") Clock clock;
    private final Instant at = Instant.parse("2026-09-09T04:10:31.123456Z");

    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(at);
        // Each test gets independent evaluation slots without deleting user or source records.
        for (String table : List.of("market_analysis_publication_observation", "market_analysis_publication_collection",
                "market_analysis_publication_candle", "market_analysis_publication_zone_event")) jdbc.update("DELETE FROM " + table);
        jdbc.update("DELETE FROM market_analysis_publication");
    }

    @Test void scheduledPublicationSharesOneTimeAndRetainsUnavailability() {
        var saved = service.capture();
        var payload = store.publication(saved.id()).orElseThrow();
        assertThat(payload.path("evaluatedAt").asText()).isEqualTo(at.toString());
        assertThat(payload.path("regime").path("asOf").asText()).isEqualTo(at.toString());
        assertThat(payload.path("dynamics").path("asOf").asText()).isEqualTo(at.toString());
        assertThat(payload.path("regime").path("inputs").path("historicalReplayEligible").asBoolean()).isFalse();
        assertThat(payload.path("dynamics").path("appliedToRegime").asBoolean()).isFalse();
        assertThat(payload.path("regime").path("direction").asText()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(payload.path("inputs").path("zoneEvents").size()).isEqualTo(16);
        assertThat(payload.path("inputs").path("zoneEvents").get(0).path("status").asText()).isEqualTo("NOT_EVALUATED");
        assertThat(payload.path("settings").toString()).doesNotContain("password", "session", "apiKey", "http", "coingeckoDemoKey");
        assertThat(saved.payloadBytes()).isPositive();
    }

    @Test void repeatWithinSlotKeepsOriginalTimestampAndStoredBytes() {
        var original = service.capture();
        String before = store.publication(original.id()).orElseThrow().toString();
        when(clock.instant()).thenReturn(at.plusSeconds(15));
        var repeat = service.capture();
        assertThat(repeat).isEqualTo(original);
        assertThat(store.publication(original.id()).orElseThrow().toString()).isEqualTo(before);
        assertThat(store.publications(100)).hasSize(1);
    }

    @Test void laterSlotPublishesNewRecordWithoutBackfillingOfflineSlots() {
        var first = service.capture();
        String firstPayload = store.publication(first.id()).orElseThrow().toString();
        when(clock.instant()).thenReturn(at.plusSeconds(2 * 86400));
        var afterRestart = service.capture();
        assertThat(afterRestart.evaluatedAt()).isEqualTo(at.plusSeconds(2 * 86400));
        assertThat(afterRestart.id()).isNotEqualTo(first.id());
        assertThat(store.publications(100)).hasSize(2);
        assertThat(store.publication(first.id()).orElseThrow().toString()).isEqualTo(firstPayload);
    }

    @Test void zoneReadDoesNotEvaluateOrAdvanceTheMutableLedger() {
        var before = jdbc.queryForList("SELECT * FROM market_zone_event_scope ORDER BY scope_key");
        service.capture();
        assertThat(jdbc.queryForList("SELECT * FROM market_zone_event_scope ORDER BY scope_key")).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_zone_event", Integer.class)).isZero();
    }

    @Test void collectorFailureDoesNotReportSuccessAndNextAttemptCanRecover() {
        var publications = mock(AnalysisPublicationService.class);
        var recorder = mock(HistoryRecorder.class);
        var properties = mock(MarketDataProperties.class);
        when(properties.enabled()).thenReturn(true);
        var collector = new RegimeHistoryCollector(publications, recorder, clock, properties);
        try {
            collector.start();
            when(publications.capture()).thenThrow(new IllegalStateException("private diagnostic"));
            collector.capture();
            assertThat(collector.captureStatus().status()).isEqualTo("STORAGE_ERROR");
            assertThat(collector.captureStatus().lastPublicationId()).isNull();
            verify(recorder).failure("COMPOSITE_REGIME", at, true);
            var saved = service.capture();
            doReturn(saved).when(publications).capture();
            collector.capture();
            assertThat(collector.captureStatus().status()).isEqualTo("SUCCESS");
            assertThat(collector.captureStatus().lastPublicationId()).isEqualTo(saved.id());
            assertThat(collector.captureStatus().toString()).doesNotContain("private diagnostic");
            verify(recorder).publicationSucceeded();
        } finally { collector.stop(); }
    }

    @Test void disabledCollectorNeverCreatesPublication() {
        var publications = mock(AnalysisPublicationService.class);
        var collector = new RegimeHistoryCollector(publications, mock(HistoryRecorder.class), clock, mock(MarketDataProperties.class));
        collector.start(); collector.capture(); collector.stop();
        verifyNoInteractions(publications);
        assertThat(collector.captureStatus().status()).isEqualTo("DISABLED");
    }

    @Test void committedPublicationClearsOnlyItsOwnPreviousStorageFailure() {
        var history = mock(MarketHistoryStore.class);
        doThrow(new IllegalStateException("database unavailable")).when(history).recordFailure(any(), any(), any());
        var recorder = new HistoryRecorder(history);
        recorder.failure("COMPOSITE_REGIME", at, true);
        recorder.failure("BYBIT", at, true);
        recorder.publicationSucceeded();
        assertThat(recorder.storageErrors()).containsEntry("BYBIT", "STORAGE_ERROR").doesNotContainKey("COMPOSITE_REGIME");
    }

    @Test void transientLockFailureRetriesTheWholeCaptureAndCreatesOnlyOneRecord() {
        doThrow(new org.springframework.dao.CannotAcquireLockException("fixture contention"))
                .doCallRealMethod().when(store).acquirePublicationLock();
        var saved = service.capture();
        assertThat(store.publications(100)).extracting(AnalysisPublication.Summary::id).containsExactly(saved.id());
        verify(store, atLeast(3)).acquirePublicationLock();
    }

    @Test void repeatedTransientFailureStopsAfterThreeAttemptsWithoutPartialPublication() {
        doThrow(new org.springframework.dao.CannotAcquireLockException("fixture unavailable"))
                .when(store).acquirePublicationLock();
        assertThatThrownBy(service::capture).isInstanceOf(org.springframework.dao.CannotAcquireLockException.class);
        verify(store, times(3)).acquirePublicationLock();
        assertThat(store.publications(100)).isEmpty();
    }

    @Test void concurrentCapturesShareOneCommittedSlot() throws Exception {
        try (var workers = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = workers.submit(service::capture);
            var second = workers.submit(service::capture);
            assertThat(first.get().id()).isEqualTo(second.get().id());
        }
        assertThat(store.publications(100)).hasSize(1);
    }

    @Test void publicationDiagnosticsOnlyLogKnownConstantReasons() {
        assertThat(RegimeHistoryCollector.safeReason(new IllegalStateException("private token and SQL payload")))
                .isEqualTo("CAPTURE_OR_STORAGE_FAILURE");
        assertThat(RegimeHistoryCollector.safeReason(new IllegalStateException("Publication references an unpersisted candle version")))
                .isEqualTo("Publication references an unpersisted candle version");
    }
}
