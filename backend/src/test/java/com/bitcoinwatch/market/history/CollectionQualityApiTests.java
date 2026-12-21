package com.bitcoinwatch.market.history;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import com.bitcoinwatch.market.derivatives.FundingQuoteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false", "spring.datasource.url=jdbc:h2:mem:collection-quality-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class CollectionQualityApiTests {
    static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoSpyBean CollectionQualityService service;
    @MockitoBean HistoryRecorder recorder;
    @MockitoBean FundingQuoteService quotes;
    @MockitoBean(name="marketDataClock") Clock clock;
    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(NOW); when(recorder.storageErrors()).thenReturn(Map.of()); when(quotes.storageErrors()).thenReturn(Map.of());
        jdbc.update("DELETE FROM market_collection_run"); jdbc.update("DELETE FROM funding_quote_run");
    }
    String insert(String provider, Instant attempted, Instant completed, String status) {
        var id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO market_collection_run VALUES (?,?,?,?,NULL,?,0)", id, provider, Timestamp.from(attempted), Timestamp.from(completed), status);
        return id;
    }
    @Test void authenticatedReadHasExactWindowAndExcludesPublicationFailuresAndFutureCompletion() throws Exception {
        insert("COINGECKO", NOW.minusSeconds(86400), NOW.minusSeconds(86399), "SUCCESS");
        insert("COINGECKO", NOW.minusSeconds(86401), NOW.minusSeconds(86400), "SUCCESS");
        insert("COINGECKO", NOW.minusSeconds(10), NOW.plusSeconds(1), "SOURCE_ERROR");
        insert("COINGECKO", NOW, NOW, "SUCCESS");
        insert("COMPOSITE_REGIME", NOW.minusSeconds(20), NOW.minusSeconds(19), "STORAGE_ERROR");
        mvc.perform(get("/api/v1/market/history/collection-quality").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("collection-quality-v4")).andExpect(jsonPath("$.windowHours").value(24))
                .andExpect(jsonPath("$.rows[2].recordedRuns").value(1)).andExpect(jsonPath("$.rows[2].successes").value(1))
                .andExpect(jsonPath("$.rows[2].longestGap").isEmpty()).andExpect(jsonPath("$.rows[0].lastRecordedStatus").value("NO_RECORDS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_collection_run", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_update_checkpoint", Integer.class)).isZero();
    }
    @Test void endpointRequiresAuthenticationAndAllowsOnlyBoundedWindows() throws Exception {
        mvc.perform(get("/api/v1/market/history/collection-quality")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/history/collection-quality?hours=168").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.windowHours").value(168));
        mvc.perform(get("/api/v1/market/history/collection-quality?hours=72").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/collection-quality?hours=24&hours=168").with(user("viewer"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/market/history/collection-quality?hours=24&collector=COINGECKO").with(user("viewer"))).andExpect(status().isBadRequest());
    }
    @Test void storageFailureIsServiceUnavailableAndDoesNotExposeCause() throws Exception {
        doThrow(new org.springframework.dao.DataRetrievalFailureException("fixture-internal-detail")).when(service).report(anyInt());
        var body = mvc.perform(get("/api/v1/market/history/collection-quality").with(user("viewer"))).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("COLLECTION_QUALITY_UNAVAILABLE")).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("fixture-internal-detail");
    }
    @Test void oversizedWindowFailsWithoutPublishingPartialCounts() {
        var rows = IntStream.range(0, CollectionQualityService.MAX_RUNS + 1).mapToObj(i -> new Object[]{UUID.randomUUID().toString(), "BYBIT",
                Timestamp.from(NOW.minusSeconds(60)), Timestamp.from(NOW.minusSeconds(59)), "SUCCESS"}).toList();
        jdbc.batchUpdate("INSERT INTO market_collection_run VALUES (?,?,?,?,NULL,?,0)", rows);
        assertThatThrownBy(() -> service.report(24)).isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
    }
    @Test void sevenDayWindowIncludesOnlyItsOwnCompletedRangeWithoutWrites() throws Exception {
        insert("COINGECKO", NOW.minusSeconds(6 * 86400L), NOW.minusSeconds(6 * 86400L - 1), "SUCCESS");
        insert("COINGECKO", NOW.minusSeconds(7 * 86400L), NOW.minusSeconds(7 * 86400L - 1), "SUCCESS");
        insert("COINGECKO", NOW.minusSeconds(7 * 86400L + 1), NOW.minusSeconds(7 * 86400L), "SUCCESS");
        insert("COINGECKO", NOW.minusSeconds(60), NOW.plusSeconds(1), "SOURCE_ERROR");
        mvc.perform(get("/api/v1/market/history/collection-quality?hours=168").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("collection-quality-v4"))
                .andExpect(jsonPath("$.windowHours").value(168))
                .andExpect(jsonPath("$.rows[2].recordedRuns").value(2))
                .andExpect(jsonPath("$.rows[2].successes").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_collection_run", Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_update_checkpoint", Integer.class)).isZero();
    }
    void quoteRun(String provider, Instant attempted, Instant completed, String status) {
        jdbc.update("INSERT INTO funding_quote_run VALUES (?,?,?,?,?)", UUID.randomUUID().toString(), provider, Timestamp.from(attempted), Timestamp.from(completed), status);
    }
    @Test void quoteHistoryUsesItsOwnRowsWindowAndRuntimeErrorsWithoutMixingSettlements() throws Exception {
        insert("BYBIT", NOW.minusSeconds(60), NOW.minusSeconds(59), "SUCCESS");
        quoteRun("BYBIT", NOW.minusSeconds(86400), NOW.minusSeconds(86399), "SUCCESS");
        quoteRun("BYBIT", NOW.minusSeconds(86401), NOW.minusSeconds(86400), "SUCCESS");
        quoteRun("BYBIT", NOW.minusSeconds(10), NOW.plusSeconds(1), "SUCCESS");
        quoteRun("BYBIT", NOW, NOW, "SUCCESS");
        quoteRun("BYBIT", NOW.minusSeconds(60), NOW.minusSeconds(59), "SOURCE_ERROR");
        quoteRun("BINANCE_FUTURES", NOW.minusSeconds(120), NOW.minusSeconds(119), "STORAGE_ERROR");
        when(quotes.storageErrors()).thenReturn(Map.of("BYBIT", "STORAGE_ERROR"));
        mvc.perform(get("/api/v1/market/history/collection-quality").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows.length()").value(8))
                .andExpect(jsonPath("$.rows[5].successes").value(1)).andExpect(jsonPath("$.rows[5].runtimeStorageError").value(false))
                .andExpect(jsonPath("$.rows[6].collector").value("BINANCE_FUNDING_QUOTE")).andExpect(jsonPath("$.rows[6].storageFailures").value(1))
                .andExpect(jsonPath("$.rows[7].collector").value("BYBIT_FUNDING_QUOTE"))
                .andExpect(jsonPath("$.rows[7].recordedRuns").value(2)).andExpect(jsonPath("$.rows[7].successes").value(1))
                .andExpect(jsonPath("$.rows[7].sourceFailures").value(1)).andExpect(jsonPath("$.rows[7].storageFailures").value(0))
                .andExpect(jsonPath("$.rows[7].runtimeStorageError").value(true))
                .andExpect(jsonPath("$.rows[7].longestGap.seconds").value(86340));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote_run", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_update_checkpoint", Integer.class)).isZero();
        verify(quotes, never()).capture();
    }
    @Test void sharedLimitIncludesBothTablesRatherThanTruncatingOneCategory() {
        var rows = IntStream.range(0, CollectionQualityService.MAX_RUNS).mapToObj(i -> new Object[]{UUID.randomUUID().toString(), "BYBIT",
                Timestamp.from(NOW.minusSeconds(60)), Timestamp.from(NOW.minusSeconds(59)), "SUCCESS"}).toList();
        jdbc.batchUpdate("INSERT INTO market_collection_run VALUES (?,?,?,?,NULL,?,0)", rows);
        quoteRun("BYBIT", NOW.minusSeconds(60), NOW.minusSeconds(59), "SOURCE_ERROR");
        assertThatThrownBy(() -> service.report(24)).isInstanceOf(org.springframework.dao.DataRetrievalFailureException.class);
    }
    @Test void failureDetailsUseStoredIdsAndOnlyEligibleLaterSuccessWithoutWrites() throws Exception {
        var failed = insert("BYBIT", NOW.minusSeconds(300), NOW.minusSeconds(290), "SOURCE_ERROR");
        var succeeded = insert("BYBIT", NOW.minusSeconds(200), NOW.minusSeconds(190), "SUCCESS");
        var latestFailed = insert("BYBIT", NOW.minusSeconds(60), NOW.minusSeconds(59), "STORAGE_ERROR");
        insert("BYBIT", NOW.minusSeconds(50), NOW.plusSeconds(1), "SUCCESS");
        insert("BYBIT", NOW.minusSeconds(86401), NOW.minusSeconds(86400), "SOURCE_ERROR");
        quoteRun("BYBIT", NOW.minusSeconds(40), NOW.minusSeconds(39), "SUCCESS");
        when(recorder.storageErrors()).thenReturn(Map.of("BYBIT", "STORAGE_ERROR"));
        mvc.perform(get("/api/v1/market/history/collection-quality").with(user("viewer"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[5].failureDetails.total").value(2))
                .andExpect(jsonPath("$.rows[5].failureDetails.limit").value(5))
                .andExpect(jsonPath("$.rows[5].failureDetails.omitted").value(0))
                .andExpect(jsonPath("$.rows[5].failureDetails.items[0].id").value(latestFailed))
                .andExpect(jsonPath("$.rows[5].failureDetails.items[0].followingSuccess").isEmpty())
                .andExpect(jsonPath("$.rows[5].failureDetails.items[1].id").value(failed))
                .andExpect(jsonPath("$.rows[5].failureDetails.items[1].followingSuccess.id").value(succeeded))
                .andExpect(jsonPath("$.rows[5].runtimeStorageError").value(true))
                .andExpect(jsonPath("$.rows[7].failureDetails.items").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_collection_run", Integer.class)).isEqualTo(5);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote_run", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_update_checkpoint", Integer.class)).isZero();
    }
}
