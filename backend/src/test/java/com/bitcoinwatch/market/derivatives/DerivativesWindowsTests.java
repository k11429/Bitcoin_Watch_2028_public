package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.history.MarketHistoryStore;
import com.bitcoinwatch.market.history.MarketHistoryStore.ObservationVersion;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DerivativesWindowsTests {
    static final Instant NOW = Instant.parse("2026-09-09T15:00:00Z");
    static final String PROVIDER = "BYBIT", SOURCE = "https://api.bybit.com";
    final MarketHistoryStore history = mock(MarketHistoryStore.class);
    final DerivativesService derivatives = mock(DerivativesService.class);
    final FundingQuoteService quotes = mock(FundingQuoteService.class);
    final FundingQuoteStore quoteStore = mock(FundingQuoteStore.class);
    final DerivativesProperties properties = new DerivativesProperties(true, true, true, Duration.ofSeconds(60), Duration.ofMinutes(3),
            Duration.ofSeconds(8), URI.create("https://fapi.binance.com"), URI.create(SOURCE));
    final DerivativesWindowsService service = new DerivativesWindowsService(derivatives, quotes, quoteStore, history, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    DerivativesSnapshot snapshot;
    @BeforeEach void setUp() {
        snapshot = new DerivativesSnapshot(PROVIDER, NOW, SOURCE, List.of(), List.of(point(NOW, "120")), List.of(point(NOW, "100000")), "BYBIT_SINGLE_SIDE");
        capture(null);
        when(quotes.capture()).thenReturn(Map.of());
        when(history.observations(eq("OPEN_INTEREST_BTC"), eq(PROVIDER), eq("BTCUSDT"), any(), any(), eq(NOW), eq(500)))
                .thenAnswer(call -> List.of(observation(call.getArgument(3), call.getArgument(3).equals(NOW) ? "120" : "100", "BYBIT_SINGLE_SIDE")));
    }
    void capture(String error) {
        var context = new DerivativesEngine().analyze(Map.of(PROVIDER, new DerivativesEngine.Observation(true, snapshot, NOW, error)), NOW, Duration.ofMinutes(3));
        when(derivatives.captureAt(NOW)).thenReturn(new DerivativesService.Captured(context, Map.of(PROVIDER, snapshot)));
    }
    DerivativesWindowsService.Provider result() { return service.report().providers().get(1); }
    static DerivativesSnapshot.Point point(Instant at, String value) { return new DerivativesSnapshot.Point(at, new BigDecimal(value)); }
    static ObservationVersion observation(Instant at, String value, String basis) {
        return new ObservationVersion(at.toString(), 1, PROVIDER, "OPEN_INTEREST_BTC", "BTCUSDT", "BTC", "derivatives-observation-v1",
                basis, SOURCE, at, at, new BigDecimal(value), NOW, null);
    }
    static FundingQuote quote(Instant observed, String value, Instant next, Integer minutes) {
        return new FundingQuote(PROVIDER, observed, observed, SOURCE + "/ticker", new BigDecimal(value), next, minutes);
    }
    @Test void allSixOiWindowsUseQuantityAndAnExactSevenDayQueryNotTheNewest500Points() {
        var oi = result().oi();
        assertThat(oi.status()).isEqualTo("READY");
        assertThat(oi.notionalUsdt()).isEqualByComparingTo("12000000");
        assertThat(oi.windows()).extracting(DerivativesWindowsService.Window::window).containsExactly("5m", "15m", "1h", "4h", "24h", "7d");
        assertThat(oi.windows()).allSatisfy(w -> { assertThat(w.status()).isEqualTo("READY"); assertThat(w.change()).isEqualByComparingTo("20"); });
        var sevenDays = NOW.minus(Duration.ofDays(7));
        verify(history).observations("OPEN_INTEREST_BTC", PROVIDER, "BTCUSDT", sevenDays, sevenDays, NOW, 500);
        assertThat(service.report().appliedToRegime()).isFalse();
    }
    @Test void absentBaselineIsNotZeroAndDoesNotInvalidateOtherWindows() {
        var target = NOW.minusSeconds(300);
        when(history.observations("OPEN_INTEREST_BTC", PROVIDER, "BTCUSDT", target, target, NOW, 500)).thenReturn(List.of());
        assertThat(result().oi().windows().getFirst().status()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(result().oi().windows().getFirst().change()).isNull();
        assertThat(result().oi().windows().getLast().change()).isEqualByComparingTo("20");
    }
    @Test void cannotCrossOiDefinitionsOrUseZeroBaselines() {
        var target = NOW.minusSeconds(300);
        when(history.observations("OPEN_INTEREST_BTC", PROVIDER, "BTCUSDT", target, target, NOW, 500))
                .thenReturn(List.of(observation(target, "100", "BYBIT_BOTH_SIDES_DIVIDED_BY_TWO")));
        assertThat(result().oi().windows().getFirst().status()).isEqualTo("SERIES_CHANGED");
        when(history.observations("OPEN_INTEREST_BTC", PROVIDER, "BTCUSDT", target, target, NOW, 500))
                .thenReturn(List.of(observation(target, "0", "BYBIT_SINGLE_SIDE")));
        assertThat(result().oi().windows().getFirst().status()).isEqualTo("INVALID_VALUE");
    }
    @Test void staleAndFailedCurrentOiCanOnlyBeReferenceValues() {
        capture("HTTP 429");
        assertThat(result().oi().status()).isEqualTo("ERROR");
        assertThat(result().oi().windows()).allSatisfy(w -> assertThat(w.change()).isNull());
        snapshot = new DerivativesSnapshot(PROVIDER, NOW.minusSeconds(1000), SOURCE, List.of(),
                List.of(point(NOW.minusSeconds(1000), "120")), List.of(), "BYBIT_SINGLE_SIDE");
        capture(null);
        assertThat(result().oi().status()).isEqualTo("STALE");
    }
    @Test void unchangedAndNegativeOiAreSupported() {
        assertThat(DerivativesWindowsService.percentChange(new BigDecimal("100"), new BigDecimal("100"))).isZero();
        assertThat(DerivativesWindowsService.percentChange(new BigDecimal("80"), new BigDecimal("100"))).isEqualByComparingTo("-20");
    }
    @Test void fundingDifferencesUsePercentagePointsIncludingCrossingZero() {
        var current = quote(NOW, "0.0002", NOW.plusSeconds(3600), 480);
        var baseline = quote(NOW.minusSeconds(300), "-0.0001", current.nextFundingAt(), 480);
        var window = DerivativesWindowsService.quoteWindow("5m", current, baseline, NOW.minusSeconds(300));
        assertThat(window.change()).isEqualByComparingTo("0.03");
        assertThat(window.unit()).isEqualTo("%p");
        assertThat(DerivativesWindowsService.quoteWindow("5m", current,
                quote(NOW.minusSeconds(300), "0", current.nextFundingAt(), 480), NOW.minusSeconds(300)).change()).isEqualByComparingTo("0.02");
    }
    @Test void quoteRoundAndIntervalChangesAreExplicitAndNotSettledRateSubstitutions() {
        var current = quote(NOW, "0.0002", NOW.plusSeconds(3600), 480);
        var old = quote(NOW.minusSeconds(86400), "0.0001", NOW.minusSeconds(80000), 480);
        assertThat(DerivativesWindowsService.quoteWindow("24h", current, old, old.observedAt()).status()).isEqualTo("ROUND_CHANGED");
        var unknown = quote(old.observedAt(), "0.0001", old.nextFundingAt(), null);
        var missing = DerivativesWindowsService.quoteWindow("24h", current, unknown, old.observedAt());
        assertThat(missing.status()).isEqualTo("INTERVAL_UNKNOWN"); assertThat(missing.change()).isNull();
        var changed = quote(old.observedAt(), "0.0001", old.nextFundingAt(), 60);
        assertThat(DerivativesWindowsService.quoteWindow("24h", current, changed, old.observedAt()).status()).isEqualTo("INTERVAL_CHANGED");
        var sameUnknown = quote(NOW.minusSeconds(300), "0.0001", current.nextFundingAt(), null);
        assertThat(DerivativesWindowsService.quoteWindow("5m", current, sameUnknown, sameUnknown.observedAt()).status()).isEqualTo("SAME_ROUND_UNVERIFIED");
    }
    @Test void quotesMustBeOnOrBeforeTargetWithinTwoMinutesAndFromSameSource() {
        var current = quote(NOW, "0.0002", NOW.plusSeconds(3600), 480); var target = NOW.minusSeconds(300);
        assertThat(DerivativesWindowsService.quoteWindow("5m", current, null, target).change()).isNull();
        for (int offset : List.of(-121, 1)) assertThat(DerivativesWindowsService.quoteWindow("5m", current,
                quote(target.plusSeconds(offset), "0.0001", current.nextFundingAt(), 480), target).status()).isEqualTo("INSUFFICIENT_HISTORY");
        assertThat(DerivativesWindowsService.quoteWindow("5m", current,
                quote(target.minusSeconds(120), "0.0001", current.nextFundingAt(), 480), target).status()).isEqualTo("READY");
        var different = new FundingQuote(PROVIDER, target, target, "https://different.test", BigDecimal.ZERO, current.nextFundingAt(), 480);
        assertThat(DerivativesWindowsService.quoteWindow("5m", current, different, target).change()).isNull();
    }
    @Test void sourceFailureAndExpiredNextRoundInvalidateLiveChanges() {
        var current = quote(NOW.minusSeconds(60), "0.0001", NOW.plusSeconds(3600), 480);
        when(quotes.capture()).thenReturn(Map.of(PROVIDER, new FundingQuoteStore.State(current, NOW, "SOURCE_ERROR")));
        assertThat(result().live().status()).isEqualTo("SOURCE_ERROR");
        assertThat(result().live().windows()).allSatisfy(w -> assertThat(w.change()).isNull());
        var expired = quote(NOW.minusSeconds(60), "0.0001", NOW, 480);
        when(quotes.capture()).thenReturn(Map.of(PROVIDER, new FundingQuoteStore.State(expired, NOW, "SUCCESS")));
        assertThat(result().live().status()).isEqualTo("STALE");
    }
    @Test void newQuotesCannotAffectCapturedReportFromBeforeTheirReceipt() {
        var future = quote(NOW.plusSeconds(1), "0.0001", NOW.plusSeconds(3600), 480);
        when(quotes.capture()).thenReturn(Map.of(PROVIDER, new FundingQuoteStore.State(future, NOW, "SUCCESS")));
        assertThat(result().live().ratePercent()).isNull();
    }
    @Test void quoteAndHistoryStoreFailuresAreIsolated() {
        when(quoteStore.before(anyString(), any(), any())).thenThrow(new IllegalStateException("private details"));
        when(quotes.capture()).thenReturn(Map.of(PROVIDER, new FundingQuoteStore.State(quote(NOW, "0.0001", NOW.plusSeconds(3600), 480), NOW, "SUCCESS")));
        assertThat(result().live().status()).isEqualTo("STORAGE_ERROR");
        assertThat(result().oi().status()).isEqualTo("READY");
    }
}
