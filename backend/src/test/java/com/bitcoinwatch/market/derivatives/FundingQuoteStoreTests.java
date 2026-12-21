package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:funding-quote-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class FundingQuoteStoreTests {
    @Autowired FundingQuoteStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean(name="marketDataClock") Clock clock;
    static final Instant NOW = DerivativesWindowsTests.NOW;
    @BeforeEach void reset() {
        when(clock.instant()).thenReturn(NOW.plusSeconds(1000));
        jdbc.update("DELETE FROM funding_quote_run");
        jdbc.update("DELETE FROM funding_quote");
        jdbc.update("UPDATE funding_quote_collection SET attempted_at=NULL,status=NULL");
    }
    FundingQuote quote(Instant received, String value) {
        return new FundingQuote("BYBIT", NOW, received, "https://api.bybit.com/ticker", new BigDecimal(value), NOW.plusSeconds(3600), 480);
    }
    @Test void duplicateSourceTimePreservesFirstReceiptAndRestorePreservesFailure() {
        store.save(quote(NOW, "0.000123456789"), NOW, id());
        store.save(quote(NOW.plusSeconds(1), "0.0001234567890"), NOW.plusSeconds(1), id());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM funding_quote", Integer.class)).isEqualTo(1);
        store.failure("BYBIT", NOW.plusSeconds(2), "SOURCE_ERROR", id());
        var restored = new FundingQuoteStore(jdbc, clock).restore("BYBIT", NOW.plusSeconds(3));
        assertThat(restored.status()).isEqualTo("SOURCE_ERROR");
        assertThat(restored.quote().receivedAt()).isEqualTo(NOW);
        assertThat(restored.quote().rate()).isEqualByComparingTo("0.000123456789");
    }
    @Test void noLookAheadReceiptOrTargetAndNoOverwriteOfConflictingSourceTime() {
        store.save(quote(NOW.plusSeconds(60), "0.001"), NOW, id());
        assertThat(store.before("BYBIT", NOW, NOW.plusSeconds(59))).isEmpty();
        assertThat(store.before("BYBIT", NOW.minusSeconds(1), NOW.plusSeconds(60))).isEmpty();
        assertThat(store.before("BYBIT", NOW, NOW.plusSeconds(60))).isPresent();
        assertThatThrownBy(() -> store.save(quote(NOW.plusSeconds(120), "0.002"), NOW.plusSeconds(120), id()))
                .isInstanceOf(org.springframework.dao.InvalidDataAccessApiUsageException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThat(store.before("BYBIT", NOW, NOW.plusSeconds(120)).orElseThrow().rate()).isEqualByComparingTo("0.001");
    }
    @Test void sevenDayBaselineRemainsQueryableBeyondTenThousandNewerQuotes() {
        var old = NOW.minusSeconds(604800);
        var quote = new FundingQuote("BYBIT", old, old, "https://api.bybit.com/ticker", BigDecimal.ZERO, old.plusSeconds(3600), 480);
        store.save(quote, old, id());
        // Direct SQL fixture only in this isolated test database; production collection is append-only.
        jdbc.batchUpdate("INSERT INTO funding_quote VALUES (?,?,?,?,?,?,?)", java.util.stream.IntStream.range(1, 10081).mapToObj(i -> {
            var at = old.plusSeconds(i * 60L);
            return new Object[]{"BYBIT", java.sql.Timestamp.from(at), java.sql.Timestamp.from(at), "https://api.bybit.com/ticker", "0.0001", java.sql.Timestamp.from(at.plusSeconds(3600)), 480};
        }).toList());
        assertThat(store.before("BYBIT", old, NOW).orElseThrow().rate()).isZero();
        assertThat(store.before("BYBIT", NOW, NOW).orElseThrow().observedAt()).isEqualTo(NOW);
    }
    @Test void endpointRequiresLoginAndDisabledSourcesKeepSixEmptyWindows() throws Exception {
        mvc.perform(get("/api/v1/market/derivatives/windows")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/derivatives/windows").with(user("viewer").roles("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value("derivatives-windows-v1"))
                .andExpect(jsonPath("$.appliedToRegime").value(false)).andExpect(jsonPath("$.providers.length()").value(2))
                .andExpect(jsonPath("$.providers[0].oi.status").value("DISABLED"))
                .andExpect(jsonPath("$.providers[0].live.status").value("DISABLED"))
                .andExpect(jsonPath("$.providers[0].oi.windows.length()").value(6))
                .andExpect(jsonPath("$.providers[0].oi.windows[5].change").doesNotExist())
                .andExpect(jsonPath("$.providers[0].live.windows[5].window").value("7d"));
    }
    static String id() { return UUID.randomUUID().toString(); }
    @Test void everyCompletedRunIsRecordedEvenWhenSourceQuoteIsUnchanged() {
        store.save(quote(NOW, "0.001"), NOW, id());
        store.save(quote(NOW.plusSeconds(60), "0.001"), NOW.plusSeconds(60), id());
        store.failure("BYBIT", NOW.plusSeconds(120), "SOURCE_ERROR", id());
        store.failure("BYBIT", NOW.plusSeconds(180), "STORAGE_ERROR", id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForList("SELECT status FROM funding_quote_run ORDER BY attempted_at", String.class))
                .containsExactly("SUCCESS", "SUCCESS", "SOURCE_ERROR", "STORAGE_ERROR");
        assertThat(jdbc.queryForList("SELECT completed_at FROM funding_quote_run", java.sql.Timestamp.class))
                .allSatisfy(at -> assertThat(at.toInstant()).isEqualTo(NOW.plusSeconds(1000)));
        assertThat(new FundingQuoteStore(jdbc, clock).restore("BYBIT", NOW.plusSeconds(1000)).status()).isEqualTo("STORAGE_ERROR");
    }
    @Test void runFailureRollsBackQuoteAndLatestStateWithoutOverwritingAnEarlierOutcome() {
        var sameRun = id();
        store.failure("BYBIT", NOW.minusSeconds(1), "SOURCE_ERROR", sameRun);
        assertThatThrownBy(() -> store.save(quote(NOW, "0.001"), NOW, sameRun)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote", Integer.class)).isZero();
        assertThat(store.restore("BYBIT", NOW).status()).isEqualTo("SOURCE_ERROR");
        assertThat(store.restore("BYBIT", NOW).attemptedAt()).isEqualTo(NOW.minusSeconds(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote_run", Integer.class)).isEqualTo(1);
    }
    @Test void uncertainSuccessCannotBeRecordedAgainAsAFailure() {
        var sameRun = id();
        store.save(quote(NOW, "0.001"), NOW, sameRun);
        assertThatThrownBy(() -> store.failure("BYBIT", NOW, "STORAGE_ERROR", sameRun)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
        assertThat(store.restore("BYBIT", NOW).status()).isEqualTo("SUCCESS");
        assertThat(jdbc.queryForList("SELECT status FROM funding_quote_run", String.class)).containsExactly("SUCCESS");
    }
    @Test void invalidCompletionDoesNotCommitAPartialSuccessOrInventAClockTime() {
        when(clock.instant()).thenReturn(NOW.minusSeconds(1));
        assertThatThrownBy(() -> store.save(quote(NOW, "0.001"), NOW, id())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM funding_quote_run", Integer.class)).isZero();
        assertThat(store.restore("BYBIT", NOW).status()).isNull();
    }
}
