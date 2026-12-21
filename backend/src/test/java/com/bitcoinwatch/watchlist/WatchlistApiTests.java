package com.bitcoinwatch.watchlist;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import com.bitcoinwatch.market.MarketDataProviderId;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Collectors;

@SpringBootTest(properties = {"app.market-data.enabled=false", "app.candle-data.enabled=false", "app.derivatives.enabled=false", "app.environment.enabled=false", "app.history-recovery.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:watchlist-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class WatchlistApiTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired WatchlistStore store;
    @MockitoBean WatchlistMarketClient client;
    static final long A = 92001, B = 92002;
    static final String API = "/api/me/watchlist", HEADER = WatchlistController.ACCOUNT_HEADER;
    @BeforeEach void prepare() throws Exception {
        when(client.describe(org.mockito.ArgumentMatchers.any())).thenAnswer(invocation -> invocation.getArgument(0));
        for (var provider : new MarketDataProviderId[]{MarketDataProviderId.UPBIT, MarketDataProviderId.BINANCE_SPOT}) {
            var markets = new ArrayList<>(WatchlistCatalog.MARKETS.stream().filter(m -> m.provider() == provider).toList());
            markets.add(WatchlistCatalog.find(provider.name(), provider == MarketDataProviderId.UPBIT ? "KRW-LINK" : "LINKUSDT"));
            when(client.listings(provider)).thenReturn(new WatchlistMarketClient.Listings(markets.stream().map(WatchlistCatalog.Market::symbol).collect(Collectors.toSet()), Instant.now(), markets, Set.of()));
        }
        jdbc.update("DELETE FROM personal_watchlist"); jdbc.update("DELETE FROM watchlist_membership_event");
        jdbc.update("DELETE FROM users WHERE id IN (?,?)", A, B);
        for (long id : new long[]{A, B}) jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role,status,must_change_password) VALUES (?,?,?,'fixture','USER','ACTIVE',FALSE)", id, "watch-" + id, "Watch fixture");
    }
    AppUserPrincipal principal(long id) {
        var user = UserAccount.create("watch-" + id, null, "Watch", "fixture", UserRole.USER, false, Instant.now());
        ReflectionTestUtils.setField(user, "id", id); return AppUserPrincipal.from(user);
    }
    @Test void anonymousCannotReadOrChangeAndCsrfIsRequired() throws Exception {
        mvc.perform(get(API)).andExpect(status().isUnauthorized());
        mvc.perform(post(API).with(user(principal(A))).header(HEADER, A).contentType("application/json").content("{\"provider\":\"UPBIT\",\"symbol\":\"KRW-ETH\"}")).andExpect(status().isForbidden());
    }
    @Test void startsEmptyAndOnlyShowsOwnItems() throws Exception {
        store.change(A, WatchlistCatalog.find("UPBIT", "KRW-ETH"), true);
        mvc.perform(get(API).with(user(principal(B))).header(HEADER, B)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get(API).with(user(principal(A))).header(HEADER, A)).andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value(A)).andExpect(jsonPath("$.items[0].market.symbol").value("KRW-ETH")).andExpect(jsonPath("$.items[0].status").value("DISABLED"));
    }
    @Test void crossTabAccountMismatchAndUserSelectionAreRejected() throws Exception {
        mvc.perform(get(API).with(user(principal(B))).header(HEADER, A)).andExpect(status().isConflict());
        mvc.perform(get(API).with(user(principal(A))).header(HEADER, A).param("userId", Long.toString(B))).andExpect(status().isBadRequest());
        mvc.perform(get(API).with(user(principal(A)))).andExpect(status().isBadRequest());
    }
    @Test void mutationRejectsUnknownFieldsAndUnsupportedSymbols() throws Exception {
        for (String body : new String[]{"{\"provider\":\"UPBIT\",\"symbol\":\"KRW-ETH\",\"userId\":92002}", "{\"provider\":\"UPBIT\",\"symbol\":\"KRW-UNKNOWN\"}"})
            mvc.perform(post(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        assertThat(store.list(A)).isEmpty();
    }
    @Test void addRemoveAreIdempotentAndRetainMembershipHistory() throws Exception {
        String body = "{\"provider\":\"BINANCE_SPOT\",\"symbol\":\"ETHUSDT\"}";
        for (int i = 0; i < 2; i++) mvc.perform(post(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertThat(store.list(A)).hasSize(1);
        // A different user's delete cannot touch A's row.
        mvc.perform(delete(API).with(user(principal(B))).with(csrf().asHeader()).header(HEADER, B).contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertThat(store.list(A)).hasSize(1);
        for (int i = 0; i < 2; i++) mvc.perform(delete(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertThat(store.list(A)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM watchlist_membership_event WHERE user_id=?", Integer.class, A)).isEqualTo(2);
    }
    @Test void boundedCatalogStoresTenDistinctMarkets() {
        WatchlistCatalog.MARKETS.forEach(m -> store.change(A, m, true));
        assertThat(store.list(A)).hasSize(10);
        store.change(A, WatchlistCatalog.MARKETS.getFirst(), true);
        assertThat(store.list(A)).hasSize(10);
        assertThatThrownBy(() -> store.change(A, WatchlistCatalog.find("UPBIT", "KRW-LINK"), true))
                .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class, e -> assertThat(e.getStatusCode().value()).isEqualTo(422));
    }
    @Test void dynamicAltRegistrationAndMembershipProtectedSignal() throws Exception {
        String body = "{\"provider\":\"UPBIT\",\"symbol\":\"KRW-LINK\"}";
        mvc.perform(post(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isNoContent());
        mvc.perform(get(API + "/signal").with(user(principal(A))).header(HEADER, A).param("provider", "UPBIT").param("symbol", "KRW-LINK"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.accountId").value(A)).andExpect(jsonPath("$.analysis.market.symbol").value("KRW-LINK"))
                .andExpect(jsonPath("$.analysis.result.market").value("UPBIT:KRW-LINK"))
                .andExpect(jsonPath("$.analysis.result.ruleVersion").value("spot-signal-preview-v0.2"))
                .andExpect(jsonPath("$.analysis.result.state").value("HELD"));
        mvc.perform(get(API + "/signal").with(user(principal(B))).header(HEADER, B).param("provider", "UPBIT").param("symbol", "KRW-LINK")).andExpect(status().isNotFound());
        mvc.perform(get(API + "/signal").with(user(principal(B))).header(HEADER, A).param("provider", "UPBIT").param("symbol", "KRW-LINK")).andExpect(status().isConflict());
        mvc.perform(get(API + "/signal").with(user(principal(A))).header(HEADER, A).param("provider", "UPBIT").param("symbol", "KRW-LINK").param("userId", "92002")).andExpect(status().isBadRequest());
    }
    @Test void missingMembershipDoesNotEnqueuePublicMarketRequests() throws Exception {
        mvc.perform(get(API + "/signal").with(user(principal(A))).header(HEADER, A).param("provider", "BINANCE_SPOT").param("symbol", "LINKUSDT")).andExpect(status().isNotFound());
        verifyNoInteractions(client);
    }
    @Test void catalogueFailureDoesNotPersistRegistrationAndDelistedMarketsRemainRemovable() throws Exception {
        when(client.listings(MarketDataProviderId.UPBIT)).thenThrow(new java.io.IOException("fixture"));
        String body = "{\"provider\":\"UPBIT\",\"symbol\":\"KRW-LINK\"}";
        mvc.perform(post(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isServiceUnavailable());
        assertThat(store.list(A)).isEmpty();
        store.change(A, WatchlistCatalog.find("UPBIT", "KRW-LINK"), true);
        mvc.perform(delete(API).with(user(principal(A))).with(csrf().asHeader()).header(HEADER, A).contentType("application/json").content(body)).andExpect(status().isNoContent());
        assertThat(store.list(A)).isEmpty();
    }
    @Test void signalIsAuthenticatedAndReadOnlyAndHoldsMissingCandles() throws Exception {
        mvc.perform(get("/api/v1/market/signal")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/signal").with(user(principal(A)))).andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("HELD")).andExpect(jsonPath("$.mode").value("RESEARCH_PREVIEW"));
        mvc.perform(get("/api/v1/market/signal").with(user(principal(A))).param("symbol", "ETHUSDT")).andExpect(status().isBadRequest());
    }
}
