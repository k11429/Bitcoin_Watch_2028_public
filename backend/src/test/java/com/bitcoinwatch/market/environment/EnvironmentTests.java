package com.bitcoinwatch.market.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot.Point;
import com.bitcoinwatch.market.environment.EnvironmentEngine.Observation;

class EnvironmentTests {
    private final EnvironmentEngine engine = new EnvironmentEngine();
    private final EnvironmentPayloadMapper mapper = new EnvironmentPayloadMapper(new ObjectMapper());
    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private EnvironmentContext.Metric analyze(String id, String provider, String value, Instant end, Instant received, String error) {
        var snapshot = new EnvironmentSnapshot(provider, received, Map.of(id, List.of(new Point(end.minusSeconds(86400), end, new BigDecimal(value)))));
        return engine.analyze(Map.of(provider, new Observation(true, snapshot, received, error)), NOW, false).domains().stream()
                .flatMap(d -> d.metrics().stream()).filter(m -> m.id().equals(id)).findFirst().orElseThrow();
    }
    @ParameterizedTest
    @CsvSource({"VIX,FRED_VIX,19.99,VIX 20 미만", "VIX,FRED_VIX,20,VIX 변동성 주의", "VIX,FRED_VIX,30,VIX 높은 변동성",
            "YIELD_10Y,FRED_YIELD,4.5,높은 금리 수준", "YIELD_10Y,FRED_YIELD,4.49,금리 4.5% 미만",
            "MVRV,COINMETRICS,0.99,MVRV 1 미만 · 실현가치 아래", "MVRV,COINMETRICS,1,MVRV 1~3 구간", "MVRV,COINMETRICS,3,MVRV 3 이상 · 가치 괴리 확대"})
    void classificationBoundaries(String id, String provider, String value, String expected) {
        assertThat(analyze(id, provider, value, NOW.minusSeconds(3600), NOW, null).interpretation()).isEqualTo(expected);
    }
    @Test void disabledIsNotNeutralAndCoverageIsAvailability() {
        var result = engine.analyze(Map.of(), NOW, false);
        assertThat(result.quality()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(result.coveragePercent()).isZero();
        assertThat(result.domains()).hasSize(3);
        assertThat(result.domains().getFirst().metrics()).allMatch(m -> m.status().equals("DISABLED") && m.value() == null);
    }
    @Test void oneMacroFailurePreservesOtherMetricWithoutFullSummary() {
        var snapshot = mapper.fred("FRED_VIX", "observation_date,VIXCLS\n2026-09-07,20", NOW);
        var result = engine.analyze(Map.of("FRED_VIX", new Observation(true, snapshot, NOW, null),
                "FRED_YIELD", new Observation(true, null, NOW, "HTTP 503")), NOW, false);
        assertThat(result.domains().getFirst().quality()).isEqualTo("PARTIAL");
        assertThat(result.domains().getFirst().coveragePercent()).isEqualTo(50);
        assertThat(result.coveragePercent()).isEqualTo(11);
        assertThat(result).isEqualTo(engine.analyze(Map.of("FRED_VIX", new Observation(true, snapshot, NOW, null),
                "FRED_YIELD", new Observation(true, null, NOW, "HTTP 503")), NOW, false));
    }
    @Test void staleErrorAndFutureDataAreExcluded() {
        assertThat(analyze("VIX", "FRED_VIX", "30", NOW.minusSeconds(8 * 86400), NOW, null).status()).isEqualTo("STALE");
        assertThat(analyze("MVRV", "COINMETRICS", "2", NOW.minusSeconds(4 * 86400), NOW, null).status()).isEqualTo("STALE");
        assertThat(analyze("MVRV", "COINMETRICS", "2", NOW.minusSeconds(86400), NOW.minusSeconds(19 * 3600), null).status()).isEqualTo("STALE");
        var failed = analyze("VIX", "FRED_VIX", "30", NOW.minusSeconds(86400), NOW, "HTTP 503");
        assertThat(failed.status()).isEqualTo("ERROR"); assertThat(failed.value()).isEqualByComparingTo("30"); assertThat(failed.interpretation()).isEqualTo("판단 보류");
        assertThat(analyze("VIX", "FRED_VIX", "30", NOW.plusSeconds(1), NOW, null).value()).isNull();
        assertThat(analyze("VIX", "FRED_VIX", "30", NOW, NOW.plusSeconds(1), null).value()).isNull();
        assertThat(analyze("VIX", "FRED_VIX", "30", NOW, NOW.minusSeconds(1), null).value()).isNull();
    }
    @Test void dailyFreshnessAllowsWeekendButNotUnlimitedCarryForward() {
        assertThat(analyze("VIX", "FRED_VIX", "20", NOW.minusSeconds(7 * 86400), NOW, null).status()).isEqualTo("READY");
        assertThat(analyze("VIX", "FRED_VIX", "20", NOW.minusSeconds(7 * 86400 + 1), NOW, null).status()).isEqualTo("STALE");
        assertThat(analyze("BTC_DOMINANCE", "COINGECKO", "60", NOW.minusSeconds(3601), NOW, null).status()).isEqualTo("STALE");
    }
    @Test void activityUsesConsecutiveWeeksAndRejectsGapOrZeroBaseline() {
        List<Point> points = new ArrayList<>();
        for (int i = 0; i < 14; i++) { Instant start = NOW.minusSeconds((14L - i) * 86400); points.add(new Point(start, start.plusSeconds(86400), BigDecimal.valueOf(i < 7 ? 100 : 120))); }
        assertThat(EnvironmentEngine.activityChange(points)).isEqualByComparingTo("20");
        var gap = new ArrayList<>(points); gap.set(4, new Point(NOW, NOW, BigDecimal.ONE));
        assertThat(EnvironmentEngine.activityChange(gap)).isNull();
        for (int i = 0; i < 7; i++) points.set(i, new Point(points.get(i).start(), points.get(i).end(), BigDecimal.ZERO));
        assertThat(EnvironmentEngine.activityChange(points)).isNull();
        assertThat(EnvironmentEngine.activityChange(points.subList(0, 13))).isNull();
    }
    @Test void fredHolidayAndHeaderValidation() {
        var snapshot = mapper.fred("FRED_VIX", "observation_date,VIXCLS\r\n2026-09-04,20\r\n2026-09-05,.\r\n2026-09-06,\r\n2026-09-07,21", NOW);
        assertThat(snapshot.series().get("VIX")).hasSize(2);
        assertThat(snapshot.series().get("VIX").getLast().end()).isEqualTo(Instant.parse("2026-09-08T00:00:00Z"));
        assertThatThrownBy(() -> mapper.fred("FRED_VIX", "DATE,DGS10\n2026-09-07,4.7", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.fred("FRED_VIX", "DATE,VIXCLS\n2026-09-07,20\n2026-09-07,21", NOW)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void cryptoPreservesPercentAndUsdWithoutInventingMissingFields() {
        var snapshot = mapper.crypto("{\"data\":{\"updated_at\":1788868800,\"market_cap_percentage\":{\"btc\":60,\"eth\":12},\"total_market_cap\":{\"usd\":1234567890}}}", NOW);
        assertThat(snapshot.series().get("BTC_DOMINANCE").getFirst().value()).isEqualByComparingTo("60");
        assertThat(snapshot.series()).doesNotContainKey("VOLUME_24H");
        assertThatThrownBy(() -> mapper.crypto("{\"data\":{\"updated_at\":1788868800,\"market_cap_percentage\":{\"btc\":90,\"eth\":20}}}", NOW)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void onchainValidatesAssetPaginationAndMissingValues() {
        var snapshot = mapper.onchain("{\"data\":[{\"asset\":\"btc\",\"time\":\"2026-09-07T00:00:00Z\",\"CapMVRVCur\":\"1.2\",\"TxCnt\":null,\"AdrActCnt\":\"0\"}]}", NOW);
        assertThat(snapshot.series().get("MVRV").getFirst().value()).isEqualByComparingTo("1.2");
        assertThat(snapshot.series()).doesNotContainKey("TRANSACTIONS");
        assertThat(snapshot.series().get("ACTIVE_ADDRESSES").getFirst().value()).isZero();
        assertThatThrownBy(() -> mapper.onchain("{\"data\":[{\"asset\":\"eth\"}]}", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.onchain("{\"data\":[],\"next_page_token\":\"more\"}", NOW)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void keyConfigurationCannotLeakThroughToString() {
        assertThat(new EnvironmentProperties(true, true, true, true, "secret-value").toString()).doesNotContain("secret-value");
    }
}
