package com.bitcoinwatch.market.environment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class EnvironmentRecoveryClientTests {
    private final Instant from = Instant.parse("2026-08-01T00:00:00Z");
    private final Instant to = Instant.parse("2026-08-31T00:00:00Z");
    private EnvironmentClient client() {
        return spy(new EnvironmentClient(mock(HttpClient.class), new EnvironmentPayloadMapper(new ObjectMapper()),
                new EnvironmentProperties(true, true, true, true, ""), Clock.fixed(Instant.parse("2026-09-09T12:00:00Z"), ZoneOffset.UTC)));
    }
    @Test void coinMetricsUsesBoundedDailyRangeAndRejectsTruncatedResponse() throws Exception {
        var client = client();
        doReturn("{\"data\":[]}").when(client).get(anyString(), eq(false));
        client.fetchHistory("COINMETRICS", from, to);
        verify(client).get(contains("start_time=" + from + "&end_time=" + to + "&end_inclusive=false&page_size=100"), eq(false));
        doReturn("{\"data\":[],\"next_page_url\":\"https://example.test\"}").when(client).get(anyString(), eq(false));
        assertThatThrownBy(() -> client.fetchHistory("COINMETRICS", from, to)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void treasuryRecoveryUsesHistoricalYearThenSeparateFredFallback() throws Exception {
        var client = client();
        doThrow(new java.io.IOException()).when(client).get(startsWith("https://home.treasury.gov"), eq(false));
        doReturn("observation_date,DGS10\n2025-12-29,4.2").when(client).get(startsWith("https://fred.stlouisfed.org"), eq(false));
        var result = client.fetchHistory("FRED_YIELD", Instant.parse("2025-12-28T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"));
        verify(client).get(contains("field_tdr_date_value=2025"), eq(false));
        assertThat(result.sourceProvider()).isEqualTo("FRED_YIELD");
    }
    @Test void unsupportedSnapshotHistoryIsNeverInvented() throws Exception {
        var client = client();
        assertThatThrownBy(() -> client.fetchHistory("COINGECKO", from, to)).isInstanceOf(IllegalArgumentException.class);
        verify(client, never()).get(anyString(), anyBoolean());
    }
}
