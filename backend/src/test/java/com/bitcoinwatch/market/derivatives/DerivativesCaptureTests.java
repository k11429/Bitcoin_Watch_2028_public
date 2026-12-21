package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.history.HistoryRecorder;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

class DerivativesCaptureTests {
    private static final Instant AT = Instant.parse("2026-09-03T00:00:00Z");
    private final DerivativesClient client = mock(DerivativesClient.class);
    private final HistoryRecorder history = mock(HistoryRecorder.class);
    private final DerivativesEngine engine = spy(new DerivativesEngine());
    private DerivativesService service;
    private Map<String, DerivativesEngine.Observation> observations;

    @BeforeEach @SuppressWarnings("unchecked") void setUp() {
        var properties = new DerivativesProperties(true, true, true, Duration.ofMinutes(1), Duration.ofMinutes(3),
                Duration.ofSeconds(10), URI.create("https://example.test/binance"), URI.create("https://example.test/bybit"));
        var market = new MarketDataProperties(true, null, null, null, null, null, null, null);
        service = new DerivativesService(client, engine, properties, Clock.fixed(AT, ZoneOffset.UTC), market, history,
                new FundingHistoryRecovery(client, Clock.fixed(AT, ZoneOffset.UTC)));
        observations = (Map<String, DerivativesEngine.Observation>) ReflectionTestUtils.getField(service, "observations");
    }

    private DerivativesSnapshot snapshot(Instant received, String rate) {
        var funding = new ArrayList<DerivativesSnapshot.Point>();
        funding.add(new DerivativesSnapshot.Point(AT.minusSeconds(28_800), new BigDecimal(rate)));
        funding.add(new DerivativesSnapshot.Point(AT, new BigDecimal(rate)));
        var schedule = new FundingSchedule("BYBIT", "BTCUSDT", 480, "official-fixture", received, received,
                AT.minusSeconds(28_800), AT);
        return new DerivativesSnapshot("BYBIT", received, "https://example.test/bybit", funding,
                List.of(), List.of(), "BTC", List.of(schedule), "READY");
    }

    private DerivativesContext.ProviderContext bybit(DerivativesService.Captured captured) {
        return captured.context().providers().stream().filter(provider -> provider.provider().equals("BYBIT"))
                .findFirst().orElseThrow();
    }

    @Test void cacheReplacementCannotChangeAnEarlierCaptureOrItsFundingLists() {
        var original = snapshot(AT, "0.0004");
        observations.put("BYBIT", new DerivativesEngine.Observation(true, original, AT, null));
        var captured = service.captureAt(AT);
        var json = new ObjectMapper();
        String before = json.writeValueAsString(captured);
        observations.put("BYBIT", new DerivativesEngine.Observation(true, snapshot(AT.plusSeconds(1), "-0.0008"),
                AT.plusSeconds(1), null));
        var later = service.captureAt(AT.plusSeconds(1));

        assertThat(captured.context().asOf()).isEqualTo(AT);
        assertThat(captured.snapshots().get("BYBIT")).isSameAs(original);
        assertThat(bybit(captured).metrics().fundingRate8hPercent()).isEqualByComparingTo("0.04");
        assertThat(bybit(later).metrics().fundingRate8hPercent()).isEqualByComparingTo("-0.08");
        assertThat(json.writeValueAsString(captured)).isEqualTo(before);
        assertThatThrownBy(() -> captured.snapshots().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> captured.snapshots().get("BYBIT").funding().clear()).isInstanceOf(UnsupportedOperationException.class);
        verifyNoInteractions(client, history);
    }

    @Test void replacementDuringAnalysisCannotMixTheContextAndRetainedRawSnapshot() {
        var original = snapshot(AT, "0.0004");
        var next = snapshot(AT, "-0.0008");
        observations.put("BYBIT", new DerivativesEngine.Observation(true, original, AT, null));
        doAnswer(invocation -> {
            observations.put("BYBIT", new DerivativesEngine.Observation(true, next, AT, null));
            return invocation.callRealMethod();
        }).when(engine).analyze(anyMap(), eq(AT), any());

        var captured = service.captureAt(AT);

        assertThat(observations.get("BYBIT").snapshot()).isSameAs(next);
        assertThat(captured.snapshots().get("BYBIT")).isSameAs(original);
        assertThat(bybit(captured).metrics().fundingRate8hPercent()).isEqualByComparingTo("0.04");
        assertThat(captured.snapshots().get("BYBIT").funding().getLast().value()).isEqualByComparingTo("0.0004");
    }

    @Test void futureReceivedSnapshotIsNotRetainedAsAvailableEvidence() {
        observations.put("BYBIT", new DerivativesEngine.Observation(true, snapshot(AT.plusSeconds(1), "0.0004"),
                AT.plusSeconds(1), null));

        var captured = service.captureAt(AT);

        assertThat(captured.snapshots()).doesNotContainKey("BYBIT");
        assertThat(bybit(captured).fundingQuality()).isNotEqualTo("READY");
        assertThat(bybit(captured).priceOiQuality()).isNotEqualTo("READY");
        assertThat(captured.context().coveragePercent()).isZero();
    }

    @Test void lastSuccessfulSnapshotCanBeRetainedWithoutErasingItsCurrentCollectionFailure() {
        var original = snapshot(AT, "0.0004");
        observations.put("BYBIT", new DerivativesEngine.Observation(true, original, AT.plusSeconds(1), "수집 실패"));

        var captured = service.captureAt(AT.plusSeconds(1));

        assertThat(captured.snapshots().get("BYBIT")).isSameAs(original);
        assertThat(bybit(captured).fundingQuality()).isEqualTo("ERROR");
        assertThat(bybit(captured).priceOiQuality()).isEqualTo("ERROR");
        assertThat(bybit(captured).warnings()).anyMatch(warning -> warning.contains("수집 실패"));
        verifyNoInteractions(client, history);
    }
}
