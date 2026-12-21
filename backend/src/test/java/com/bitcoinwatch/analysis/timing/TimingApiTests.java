package com.bitcoinwatch.analysis.timing;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistStore;
import org.springframework.test.util.ReflectionTestUtils;
import java.time.Instant;
@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false","app.derivatives.enabled=false","app.environment.enabled=false","app.history-recovery.enabled=false",
 "spring.datasource.url=jdbc:h2:mem:timing-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class TimingApiTests {
 @Autowired MockMvc mvc;@Autowired JdbcTemplate jdbc;
 @Autowired WatchlistStore watchlist;
 AppUserPrincipal principal(long id) {
   var account=UserAccount.create("rules-"+id,null,"Rules","fixture",UserRole.USER,false,Instant.now());
   ReflectionTestUtils.setField(account,"id",id);return AppUserPrincipal.from(account);
 }
 @Test void anonymousCannotRead() throws Exception {mvc.perform(get("/api/v1/market/timing").param("provider","UPBIT").param("symbol","KRW-BTC")).andExpect(status().isUnauthorized());}
 @Test void emptyDatabaseReturnsThreeHeldPeriodsWithoutPersonalWrites() throws Exception {
   mvc.perform(get("/api/v1/market/timing").with(user("fixture")).param("provider","UPBIT").param("symbol","KRW-BTC"))
    .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.ruleVersion").value(TimingEngine.VERSION))
    .andExpect(jsonPath("$.periods.length()").value(3)).andExpect(jsonPath("$.periods[0].score").doesNotExist())
    .andExpect(jsonPath("$.periods[1].state").value("HELD")).andExpect(jsonPath("$.trendState.ruleVersion").value("trend-v2.1"));
   assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_decision",Integer.class)).isZero();
 }
 @Test void rejectsUnknownMarketsExtraAndDuplicateParameters() throws Exception {
   mvc.perform(get("/api/v1/market/timing").with(user("fixture")).param("provider","UPBIT").param("symbol","ETHUSDT")).andExpect(status().isBadRequest());
   mvc.perform(get("/api/v1/market/timing").with(user("fixture")).param("provider","UPBIT","BINANCE_SPOT").param("symbol","KRW-BTC")).andExpect(status().isBadRequest());
   mvc.perform(get("/api/v1/market/timing").with(user("fixture")).param("provider","UPBIT").param("symbol","KRW-BTC").param("timeframe","1m")).andExpect(status().isBadRequest());
 }
 @Test void altMembershipAccountFenceAndNoStoreContextArePreserved() throws Exception {
   long account=92501,other=92502;
   jdbc.update("DELETE FROM personal_watchlist WHERE user_id IN (?,?)",account,other);
   jdbc.update("DELETE FROM watchlist_membership_event WHERE user_id IN (?,?)",account,other);
   jdbc.update("DELETE FROM users WHERE id IN (?,?)",account,other);
   for (long id:new long[]{account,other}) jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role,status,must_change_password) VALUES (?,?,?,'fixture','USER','ACTIVE',FALSE)",id,"rules-"+id,"Rules");
   watchlist.change(account,WatchlistCatalog.find("UPBIT","KRW-ETH"),true);
   var response=mvc.perform(get("/api/v1/market/timing").with(user(principal(account))).header("X-Watchlist-Account",account).param("provider","UPBIT").param("symbol","KRW-ETH"))
     .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
     .andExpect(header().exists("X-Explanation-Context")).andExpect(jsonPath("$.accountId").value(account))
     .andExpect(jsonPath("$.symbol").value("KRW-ETH")).andExpect(jsonPath("$.application.scope").value("WATCHLIST_ALT"))
     .andExpect(jsonPath("$.application.policyVersion").value("alt-price-rules-v1"))
     .andExpect(jsonPath("$.source.status").value("DISABLED")).andExpect(jsonPath("$.source.candleCounts['1w']").value(0))
     .andExpect(jsonPath("$.periods[0].state").value("HELD")).andExpect(jsonPath("$.trendState.score").doesNotExist()).andReturn();
   String context=response.getResponse().getHeader("X-Explanation-Context");
   mvc.perform(get("/api/me/assistant/contexts/"+context).with(user(principal(other))).header("X-Assistant-Account",other)).andExpect(status().isNotFound());
   mvc.perform(get("/api/v1/market/timing").with(user(principal(other))).header("X-Watchlist-Account",other).param("provider","UPBIT").param("symbol","KRW-ETH")).andExpect(status().isNotFound());
   mvc.perform(get("/api/v1/market/timing").with(user(principal(account))).header("X-Watchlist-Account",other).param("provider","UPBIT").param("symbol","KRW-ETH")).andExpect(status().isConflict());
   mvc.perform(get("/api/v1/market/timing").with(user(principal(account))).param("provider","UPBIT").param("symbol","KRW-ETH")).andExpect(status().isBadRequest());
   mvc.perform(get("/api/v1/market/timing").with(user(principal(account))).header("X-Watchlist-Account",account).param("provider","UPBIT").param("symbol","KRW-ETH","KRW-SOL")).andExpect(status().isBadRequest());
   watchlist.change(account,WatchlistCatalog.find("UPBIT","KRW-ETH"),false);
   mvc.perform(get("/api/v1/market/timing").with(user(principal(account))).header("X-Watchlist-Account",account).param("provider","UPBIT").param("symbol","KRW-ETH")).andExpect(status().isNotFound());
   assertThat(jdbc.queryForObject("SELECT count(*) FROM market_candles WHERE symbol='KRW-ETH'",Integer.class)).isZero();
 }
}
