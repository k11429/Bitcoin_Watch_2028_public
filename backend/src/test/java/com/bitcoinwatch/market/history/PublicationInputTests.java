package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bitcoinwatch.market.derivatives.DerivativesContext;
import com.bitcoinwatch.market.derivatives.DerivativesEngine;
import com.bitcoinwatch.market.derivatives.DerivativesService;
import com.bitcoinwatch.market.derivatives.DerivativesSnapshot;
import com.bitcoinwatch.market.derivatives.FundingSchedule;
import com.bitcoinwatch.market.environment.EnvironmentContext;
import com.bitcoinwatch.market.environment.EnvironmentEngine;
import com.bitcoinwatch.market.environment.EnvironmentService;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import tools.jackson.databind.ObjectMapper;

/** Publication inputs are fixed copies, not another request to the current market caches. */
class PublicationInputTests {
    private static final Instant RECEIVED = Instant.parse("2026-09-03T00:00:00Z");
    private final Clock clock = mock(Clock.class);
    private final EnvironmentService environment = mock(EnvironmentService.class);
    private final DerivativesService derivatives = mock(DerivativesService.class);
    private final ObjectMapper json = new ObjectMapper();
    private SingleConnectionDataSource datasource;
    private JdbcTemplate jdbc;
    private MarketHistoryStore history;
    private IndicatorDynamicsService service;

    @BeforeEach void setUp() {
        // Keep the DDL session alive: H2's constant-set CHECK predicate retains its session comparator.
        datasource = new SingleConnectionDataSource("jdbc:h2:mem:publication-input-" + UUID.randomUUID()
                + ";MODE=PostgreSQL", "sa", "", true);
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V5__create_market_observation_history.sql"))
                .execute(datasource);
        jdbc = new JdbcTemplate(datasource);
        when(clock.instant()).thenReturn(RECEIVED);
        history = new MarketHistoryStore(jdbc, json, clock);
        service = new IndicatorDynamicsService(history, environment, derivatives, clock);
    }

    @AfterEach void closeFixture() { datasource.destroy(); }

    private DerivativesSnapshot funding(int count) {
        var points = new ArrayList<DerivativesSnapshot.Point>();
        for (int index = 0; index < count; index++) points.add(new DerivativesSnapshot.Point(
                RECEIVED.minusSeconds((count - 1L - index) * 28_800),
                new BigDecimal("0.00017").add(new BigDecimal("0.00001").multiply(BigDecimal.valueOf(index)))));
        var schedule = new FundingSchedule("BYBIT", "BTCUSDT", 480, "official-fixture", RECEIVED, RECEIVED,
                points.getFirst().at(), RECEIVED);
        return new DerivativesSnapshot("BYBIT", RECEIVED, "https://example.test/bybit", points,
                List.of(), List.of(), "BTC", List.of(schedule), "READY");
    }

    private DerivativesContext derivativesAt(DerivativesSnapshot snapshot, Instant at) {
        return new DerivativesEngine().analyze(Map.of("BYBIT", new DerivativesEngine.Observation(true, snapshot,
                snapshot.receivedAt(), null)), at, Duration.ofMinutes(3));
    }

    private EnvironmentContext emptyEnvironment(Instant at) {
        return new EnvironmentEngine().analyze(Map.of(), at, false);
    }

    private IndicatorDynamicsService.CapturedReport capture(DerivativesSnapshot snapshot, Instant at,
            Map<String, DerivativesSnapshot> retained) {
        return service.reportAt(at, emptyEnvironment(at), derivativesAt(snapshot, at), retained);
    }

    private IndicatorDynamicsService.MetricDynamics bybitFunding(IndicatorDynamicsService.CapturedReport report) {
        return report.report().metrics().stream().filter(metric -> metric.provider().equals("BYBIT")
                && metric.id().equals("FUNDING_RATE")).findFirst().orElseThrow();
    }

    @Test void retainedInputsNeverReadCurrentContextsOrCurrentFundingCache() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        Instant evaluated = RECEIVED.plusSeconds(60);
        when(clock.instant()).thenReturn(evaluated.plusSeconds(60));
        // These current-cache methods deliberately fail if the publication accidentally re-reads them.
        when(environment.contextAt(any())).thenThrow(new AssertionError("Publication read current environment"));
        when(derivatives.contextAt(any())).thenThrow(new AssertionError("Publication read current derivatives"));
        when(derivatives.snapshotAt(anyString(), any(), any())).thenThrow(new AssertionError("Publication read current snapshot"));

        var captured = capture(original, evaluated, Map.of("BYBIT", original));

        assertThat(captured.report().asOf()).isEqualTo(evaluated);
        assertThat(captured.report().appliedToRegime()).isFalse();
        assertThat(bybitFunding(captured).changes().getFirst().current()).isEqualByComparingTo("0.04");
        assertThat(bybitFunding(captured).path().status()).isEqualTo("READY");
        verifyNoInteractions(environment, derivatives);
    }

    @Test void laterRawFundingCorrectionDoesNotReplaceTheRetainedWarningsHistory() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        Instant evaluated = RECEIVED.plusSeconds(60);
        when(clock.instant()).thenReturn(evaluated);
        var before = capture(original, evaluated, Map.of("BYBIT", original));
        String frozen = json.writeValueAsString(before);
        String correctedId = history.savePoint(new HistoryObservation("BYBIT", "FUNDING_RATE", "BTCUSDT", "ratio",
                "derivatives-observation-v1", "settled-rate", original.source(), RECEIVED, RECEIVED,
                new BigDecimal("-0.0008"), evaluated));
        assertThat(history.observations("FUNDING_RATE", "BYBIT", "BTCUSDT", RECEIVED, evaluated, evaluated, 10)
                .getFirst().value()).isEqualByComparingTo("-0.0008");

        var after = capture(original, evaluated, Map.of("BYBIT", original));

        assertThat(after).isEqualTo(before);
        assertThat(after.observationIds()).doesNotContain(correctedId);
        assertThat(bybitFunding(after).path().latestStep()).isPositive();
        assertThat(json.writeValueAsString(before)).isEqualTo(frozen);
        assertThat(original.funding().getLast().value()).isEqualByComparingTo("0.00040");
    }

    @Test void receiptMismatchOrMissingRetainedSourceHoldsFundingWithoutGuessingItsValue() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        Instant evaluated = RECEIVED.plusSeconds(60);
        when(clock.instant()).thenReturn(evaluated);
        var differentReceipt = new DerivativesSnapshot(original.provider(), evaluated, original.source(),
                original.funding(), original.openInterestBtc(), original.pricesUsdt(), original.openInterestBasis(),
                original.fundingSchedules(), original.fundingMetadataStatus());
        for (var retained : List.of(Map.<String, DerivativesSnapshot>of(), Map.of("BYBIT", differentReceipt))) {
            var captured = capture(original, evaluated, retained);
            var metric = bybitFunding(captured);
            assertThat(metric.changes().getFirst().status()).isNotEqualTo("READY");
            assertThat(metric.changes().getFirst().current()).isNull();
            assertThat(metric.path().status()).isNotEqualTo("READY");
            assertThat(captured.observationIds()).hasSize(24).doesNotHaveDuplicates();
        }
        verifyNoInteractions(environment, derivatives);
    }

    @Test void retainedSnapshotWithWrongProviderCannotSupplyFundingEvenAtTheSameReceipt() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        var wrongProvider = new DerivativesSnapshot("BINANCE_FUTURES", RECEIVED, original.source(),
                original.funding(), List.of(), List.of(), original.openInterestBasis(), original.fundingSchedules(), "READY");

        var metric = bybitFunding(capture(original, RECEIVED, Map.of("BYBIT", wrongProvider)));

        assertThat(metric.changes().getFirst().status()).isNotEqualTo("READY");
        assertThat(metric.changes().getFirst().current()).isNull();
        assertThat(metric.path().status()).isNotEqualTo("READY");
    }

    @Test void retainedSnapshotWithAnotherSourceCannotJoinTheCapturedFundingSeries() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        var anotherSource = new DerivativesSnapshot(original.provider(), RECEIVED, "https://example.test/other-source",
                original.funding(), List.of(), List.of(), original.openInterestBasis(), original.fundingSchedules(), "READY");

        var metric = bybitFunding(capture(original, RECEIVED, Map.of("BYBIT", anotherSource)));

        assertThat(metric.changes().getFirst().status()).isNotEqualTo("READY");
        assertThat(metric.changes().getFirst().current()).isNull();
        assertThat(metric.path().status()).isNotEqualTo("READY");
    }

    @Test void environmentWithAnotherEvaluationTimeIsRejectedBeforeHistoryReads() {
        var store = mock(MarketHistoryStore.class);
        var isolated = new IndicatorDynamicsService(store, environment, derivatives, clock);
        assertThatThrownBy(() -> isolated.reportAt(RECEIVED, emptyEnvironment(RECEIVED.plusSeconds(1)),
                derivativesAt(funding(24), RECEIVED), Map.of())).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(store, environment, derivatives);
    }

    @Test void derivativesWithAnotherEvaluationTimeIsRejectedBeforeHistoryReads() {
        var store = mock(MarketHistoryStore.class);
        var isolated = new IndicatorDynamicsService(store, environment, derivatives, clock);
        assertThatThrownBy(() -> isolated.reportAt(RECEIVED, emptyEnvironment(RECEIVED),
                derivativesAt(funding(24), RECEIVED.plusSeconds(1)), Map.of())).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(store, environment, derivatives);
    }

    @Test void heldShortHistoryStillTracesEveryInspectedObservationVersion() {
        var original = funding(2);
        history.saveDerivatives(original, RECEIVED);
        var rows = history.observations("FUNDING_RATE", "BYBIT", "BTCUSDT", RECEIVED.minus(Duration.ofDays(1)),
                RECEIVED, RECEIVED, 10);

        var captured = capture(original, RECEIVED, Map.of("BYBIT", original));

        assertThat(bybitFunding(captured).currentQuality()).isEqualTo("READY");
        assertThat(bybitFunding(captured).path().status()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(bybitFunding(captured).changes().getFirst().status()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(bybitFunding(captured).path().evidenceIds()).isEmpty();
        assertThat(captured.observationIds()).containsExactlyInAnyOrderElementsOf(rows.stream()
                .map(MarketHistoryStore.ObservationVersion::id).toList());
    }

    @Test void staleCurrentEvidenceIsKeptAsHeldRatherThanNormalUnchanged() {
        var original = funding(24);
        history.saveDerivatives(original, RECEIVED);
        Instant evaluated = RECEIVED.plus(Duration.ofHours(1));
        when(clock.instant()).thenReturn(evaluated);

        var captured = capture(original, evaluated, Map.of("BYBIT", original));
        var metric = bybitFunding(captured);

        assertThat(metric.currentQuality()).isEqualTo("STALE");
        assertThat(metric.changes().getFirst().status()).isEqualTo("CURRENT_UNAVAILABLE");
        assertThat(metric.changes().getFirst().direction()).isEqualTo("UNKNOWN");
        assertThat(metric.changes().getFirst().current()).isNull();
        assertThat(metric.path().status()).isEqualTo("CURRENT_UNAVAILABLE");
        assertThat(captured.observationIds()).hasSize(24);
    }

    @Test void historyReadFailureIsExplicitAndDoesNotRevealInternalDatabaseText() {
        var brokenStore = mock(MarketHistoryStore.class);
        when(brokenStore.observations(anyString(), anyString(), anyString(), any(), any(), any(), anyInt()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("secret sql credential"));
        var isolated = new IndicatorDynamicsService(brokenStore, environment, derivatives, clock);
        var original = funding(24);

        var captured = isolated.reportAt(RECEIVED, emptyEnvironment(RECEIVED), derivativesAt(original, RECEIVED),
                Map.of("BYBIT", original));

        assertThat(bybitFunding(captured).path().status()).isEqualTo("STORAGE_ERROR");
        assertThat(bybitFunding(captured).changes().getFirst().status()).isEqualTo("STORAGE_ERROR");
        assertThat(captured.observationIds()).isEmpty();
        assertThat(json.writeValueAsString(captured)).doesNotContain("secret", "credential");
    }

    @Test void laterEnvironmentRevisionDoesNotMutateAnAlreadyCapturedReportOrItsInput() {
        var points = new ArrayList<EnvironmentSnapshot.Point>();
        for (int index = 0; index < 22; index++) {
            Instant end = RECEIVED.minus(Duration.ofDays(21L - index));
            points.add(new EnvironmentSnapshot.Point(end.minus(Duration.ofDays(1)), end, BigDecimal.valueOf(10 + index)));
        }
        var original = new EnvironmentSnapshot("FRED_VIX", RECEIVED, Map.of("VIX", points), "CBOE",
                "https://example.test/vix", List.of());
        history.saveEnvironment(original, RECEIVED);
        var input = new EnvironmentEngine().analyze(Map.of("FRED_VIX",
                new EnvironmentEngine.Observation(true, original, RECEIVED, null)), RECEIVED, false);
        var derivativeInput = new DerivativesEngine().analyze(Map.of(), RECEIVED, Duration.ofMinutes(3));
        var captured = service.reportAt(RECEIVED, input, derivativeInput, Map.of());
        String frozenInput = json.writeValueAsString(input), frozenReport = json.writeValueAsString(captured);
        Instant later = RECEIVED.plusSeconds(60);
        when(clock.instant()).thenReturn(later);
        var changedPoints = new ArrayList<>(points);
        changedPoints.set(21, new EnvironmentSnapshot.Point(points.getLast().start(), RECEIVED, BigDecimal.valueOf(99)));
        history.saveEnvironment(new EnvironmentSnapshot(original.provider(), later, Map.of("VIX", changedPoints),
                original.sourceProvider(), original.sourceUrl(), original.warnings()), later);

        var replay = service.reportAt(RECEIVED, input, derivativeInput, Map.of());

        assertThat(replay).isEqualTo(captured);
        assertThat(json.writeValueAsString(captured)).isEqualTo(frozenReport);
        assertThat(json.writeValueAsString(input)).isEqualTo(frozenInput);
        assertThat(captured.report().metrics().stream().filter(metric -> metric.id().equals("VIX"))
                .findFirst().orElseThrow().changes().getFirst().current()).isEqualByComparingTo("31");
        verifyNoInteractions(environment, derivatives);
    }
}
