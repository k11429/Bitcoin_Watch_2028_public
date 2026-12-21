package com.bitcoinwatch.market.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class EnvironmentMacroTests {
    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private static final String CSV = "DATE,OPEN,HIGH,LOW,CLOSE\n09/07/2026,15,22,14,20";
    private final EnvironmentPayloadMapper mapper = new EnvironmentPayloadMapper(new ObjectMapper());
    private static String feed(String entries) {
        return "<feed xmlns=\"http://www.w3.org/2005/Atom\" xmlns:d=\"http://schemas.microsoft.com/ado/2007/08/dataservices\""
                + " xmlns:m=\"http://schemas.microsoft.com/ado/2007/08/dataservices/metadata\">"
                + "<title>DailyTreasuryYieldCurveRateData</title>" + entries + "</feed>";
    }
    private static String row(String date, String value) {
        return "<entry><content><m:properties><d:NEW_DATE>" + date + "T00:00:00</d:NEW_DATE>"
                + "<d:BC_2YEAR>99</d:BC_2YEAR><d:BC_10YEAR>" + value + "</d:BC_10YEAR></m:properties></content></entry>";
    }
    private class StubClient extends EnvironmentClient {
        final List<String> requests = new ArrayList<>();
        final List<Object> replies;
        StubClient(Instant now, Object... replies) {
            super(null, mapper, new EnvironmentProperties(true, true, true, true, ""), Clock.fixed(now, ZoneOffset.UTC));
            this.replies = new ArrayList<>(List.of(replies));
        }
        @Override String get(String uri, boolean keyed) throws IOException, InterruptedException {
            requests.add(uri);
            Object reply = replies.removeFirst();
            if (reply instanceof IOException failure) throw failure;
            if (reply instanceof InterruptedException failure) throw failure;
            return (String) reply;
        }
    }
    @Test void cboeUsesCloseAndPreservesObservationDateAndProvenance() {
        var snapshot = mapper.cboe(CSV, NOW);
        assertThat(snapshot.series().get("VIX").getFirst().value()).isEqualByComparingTo("20");
        assertThat(snapshot.series().get("VIX").getFirst().start()).isEqualTo(Instant.parse("2026-09-07T00:00:00Z"));
        assertThat(snapshot.sourceProvider()).isEqualTo("CBOE");
        var metric = new EnvironmentEngine().analyze(Map.of("FRED_VIX", new EnvironmentEngine.Observation(true, snapshot, NOW, null)), NOW, false)
                .domains().getFirst().metrics().getFirst();
        assertThat(metric.provider()).isEqualTo("CBOE");
        assertThat(metric.source()).contains("cboe.com");
        assertThat(metric.status()).isEqualTo("READY");
    }
    @Test void cboeRejectsWrongHeaderNegativeAndConflictingDates() {
        assertThatThrownBy(() -> mapper.cboe(CSV.replace("CLOSE", "SETTLE"), NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.cboe(CSV + "\n09/07/2026,15,22,14,21", NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.cboe(CSV.replace(",20", ",-1"), NOW)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void treasurySelectsNominalTenYearPercentSortsAndSkipsMissing() {
        var snapshot = mapper.treasury(feed(row("2026-09-07", "4.78") + row("2026-09-04", "-0.01")
                + row("2026-09-03", "").replace("<d:BC_10YEAR>", "<d:BC_10YEAR m:null=\"true\">")), NOW);
        var points = snapshot.series().get("YIELD_10Y");
        assertThat(points).hasSize(2);
        assertThat(points.getLast().value()).isEqualByComparingTo("4.78");
        assertThat(points.getFirst().value()).isEqualByComparingTo("-0.01");
        assertThat(snapshot.sourceProvider()).isEqualTo("US_TREASURY");
    }
    @Test void treasuryRejectsExternalEntitiesWrongDatasetAndPagination() {
        assertThatThrownBy(() -> mapper.treasury("<!DOCTYPE feed [<!ENTITY xxe SYSTEM 'file:///does-not-exist'>]>" + feed(row("2026-09-07", "&xxe;")), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.treasury(feed("").replace("DailyTreasuryYieldCurveRateData", "DailyTreasuryRealYieldCurveRateData"), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.treasury(feed("<link rel=\"next\" href=\"https://example.invalid\"/>"), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.treasury(feed(row("2026-09-07", "4.7")).replace("BC_10YEAR", "WRONG"), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapper.treasury(feed(row("2026-09-07", "4.7") + row("2026-09-07", "4.8")), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void healthyPrimaryDoesNotRequestFred() throws Exception {
        var vix = new StubClient(NOW, CSV);
        assertThat(vix.fetch("FRED_VIX").sourceProvider()).isEqualTo("CBOE");
        assertThat(vix.requests).singleElement().asString().startsWith("https://cdn.cboe.com/");
        var yield = new StubClient(NOW, feed(row("2026-09-04", "4.78")));
        assertThat(yield.fetch("FRED_YIELD").sourceProvider()).isEqualTo("US_TREASURY");
        assertThat(yield.requests).singleElement().asString().contains("field_tdr_date_value=2026");
    }
    @ParameterizedTest
    @ValueSource(strings = {"bad html", "DATE,OPEN,HIGH,LOW,CLOSE", "DATE,OPEN,HIGH,LOW,CLOSE\n08/01/2026,1,2,1,2",
            "DATE,OPEN,HIGH,LOW,CLOSE\n09/09/2026,1,2,1,2", "DATE,OPEN,HIGH,LOW,CLOSE\n02/30/2026,1,2,1,2"})
    void invalidEmptyStaleFutureAndMalformedDatesUseFred(String primary) throws Exception {
        var client = new StubClient(NOW, primary, "DATE,VIXCLS\n2026-09-07,21");
        var result = client.fetch("FRED_VIX");
        assertThat(result.sourceProvider()).isEqualTo("FRED_VIX");
        assertThat(result.sourceUrl()).contains("fred.stlouisfed.org/series/VIXCLS");
        assertThat(client.requests).hasSize(2);
        assertThat(result.warnings()).singleElement().asString().contains("FRED 보조");
        var metric = new EnvironmentEngine().analyze(Map.of("FRED_VIX", new EnvironmentEngine.Observation(true, result, NOW, null)), NOW, false)
                .domains().getFirst().metrics().getFirst();
        assertThat(metric.status()).isEqualTo("READY");
        assertThat(metric.warnings()).anyMatch(w -> w.contains("FRED 보조"));
    }
    @Test void networkFailureFallsBackForYield() throws Exception {
        var client = new StubClient(NOW, new IOException("HTTP 503"), "DATE,DGS10\n2026-09-04,4.78");
        var result = client.fetch("FRED_YIELD");
        assertThat(result.sourceProvider()).isEqualTo("FRED_YIELD");
        assertThat(client.requests.getLast()).contains("id=DGS10");
    }
    @Test void newYearHolidayUsesPreviousYearWithoutFred() throws Exception {
        var client = new StubClient(Instant.parse("2027-01-01T12:00:00Z"), feed(""), feed(row("2026-12-31", "4.5")));
        assertThat(client.fetch("FRED_YIELD").sourceProvider()).isEqualTo("US_TREASURY");
        assertThat(client.requests).hasSize(2);
        assertThat(client.requests.getFirst()).endsWith("=2027");
        assertThat(client.requests.getLast()).endsWith("=2026");
    }
    @Test void monthBoundaryUsesAnnualFeedAndDoesNotNeedCurrentMonthRow() throws Exception {
        var client = new StubClient(Instant.parse("2026-09-01T12:00:00Z"), feed(row("2026-08-31", "4.75")));
        assertThat(client.fetch("FRED_YIELD").sourceProvider()).isEqualTo("US_TREASURY");
        assertThat(client.requests).hasSize(1);
    }
    @Test void bothFailedOrStaleFallbackCannotBeHealthy() {
        for (Object fallback : List.of(new IOException("secret"), "DATE,VIXCLS\n2026-08-01,20", "DATE,VIXCLS")) {
            var client = new StubClient(NOW, new IOException("secret"), fallback);
            assertThatThrownBy(() -> client.fetch("FRED_VIX")).isInstanceOf(IOException.class)
                    .hasMessage("Primary and fallback macro sources unavailable");
        }
    }
    @Test void interruptionDoesNotTriggerAnotherRequest() {
        var client = new StubClient(NOW, new InterruptedException("stop"));
        assertThatThrownBy(() -> client.fetch("FRED_VIX")).isInstanceOf(InterruptedException.class);
        assertThat(client.requests).hasSize(1);
    }
}
