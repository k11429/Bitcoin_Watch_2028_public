package com.bitcoinwatch.analysis.backtest;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import tools.jackson.databind.ObjectMapper;
import com.bitcoinwatch.security.AppUserPrincipal;
import com.bitcoinwatch.user.domain.UserAccount;
import com.bitcoinwatch.user.domain.UserRole;
import com.bitcoinwatch.watchlist.WatchlistCatalog;
import com.bitcoinwatch.watchlist.WatchlistStore;
import org.springframework.test.util.ReflectionTestUtils;
@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false","app.derivatives.enabled=false","app.environment.enabled=false","app.history-recovery.enabled=false",
 "spring.datasource.url=jdbc:h2:mem:backtest-tests;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class BacktestApiTests {
 @Autowired MockMvc mvc;@Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;@Autowired BacktestService service;
 @Autowired WatchlistStore watchlist;
 AppUserPrincipal principal(long id){var account=UserAccount.create("backtest-"+id,null,"Backtest","fixture",UserRole.USER,false,Instant.now());ReflectionTestUtils.setField(account,"id",id);return AppUserPrincipal.from(account);}
 BacktestEngine.Request request(){return new BacktestEngine.Request("UPBIT","KRW-BTC","1d",LocalDate.of(2025,1,1),LocalDate.of(2026,1,1),new BigDecimal("0.05"),new BigDecimal("0.02"));}
 @Test void authenticationAndCsrfProtectRun() throws Exception {
  var json=mapper.writeValueAsString(request());
  mvc.perform(post("/api/v1/market/backtests").contentType(MediaType.APPLICATION_JSON).content(json).with(csrf())).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/v1/market/backtests").with(user("fixture")).contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isForbidden());
  mvc.perform(get("/api/v1/market/backtests/00000000-0000-4000-8000-000000000001")).andExpect(status().isUnauthorized());
 }
 @Test void emptyDataRunsAsHeldWithNoPersonalWrites() throws Exception {
  var response=mvc.perform(post("/api/v1/market/backtests").with(user("fixture")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(request())))
    .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","no-store")).andReturn();
  var id=java.util.UUID.fromString(mapper.readTree(response.getResponse().getContentAsString()).get("id").asText());
  long deadline=System.nanoTime()+Duration.ofSeconds(10).toNanos();
  while(service.get(id).status().equals("RUNNING")&&System.nanoTime()<deadline)Thread.sleep(20);
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user("fixture"))).andExpect(status().isOk())
   .andExpect(jsonPath("$.status").value("COMPLETED")).andExpect(jsonPath("$.result.status").value("INSUFFICIENT_DATA"))
   .andExpect(jsonPath("$.result.version").value("btc-backtest-v2")).andExpect(jsonPath("$.result.rangeVersion").value("range-rebound-v1"))
   .andExpect(jsonPath("$.result.strategies.length()").value(0));
  assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_decision",Integer.class)).isZero();
 }
 @Test void invalidInputAndMissingJobAreRejected() throws Exception {
  mvc.perform(post("/api/v1/market/backtests").with(user("fixture")).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
  mvc.perform(get("/api/v1/market/backtests/00000000-0000-4000-8000-000000000001").with(user("fixture"))).andExpect(status().isNotFound());
 }
 @Test void altRunAndPollRequireOwnerHeaderCurrentMembershipAndCsrf() throws Exception {
  long owner=94511,other=94512;
  jdbc.update("DELETE FROM personal_watchlist WHERE user_id IN (?,?)",owner,other);
  jdbc.update("DELETE FROM watchlist_membership_event WHERE user_id IN (?,?)",owner,other);
  jdbc.update("DELETE FROM users WHERE id IN (?,?)",owner,other);
  for(long id:new long[]{owner,other})jdbc.update("INSERT INTO users(id,username,display_name,password_hash,role,status,must_change_password) VALUES (?,?,?,'fixture','USER','ACTIVE',FALSE)",id,"backtest-"+id,"Backtest");
  var market=WatchlistCatalog.find("UPBIT","KRW-ETH");
  var request=AltBacktestEngineTests.alt();String json=mapper.writeValueAsString(request);
  mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).with(csrf()).header("X-Watchlist-Account",owner).contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isNotFound());
  watchlist.change(owner,market,true);watchlist.change(other,market,true);
  mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).header("X-Watchlist-Account",owner).contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isForbidden());
  mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isBadRequest());
  mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).with(csrf()).header("X-Watchlist-Account",other).contentType(MediaType.APPLICATION_JSON).content(json)).andExpect(status().isConflict());
  var oversized=new BacktestEngine.Request("UPBIT","KRW-ETH","4h",LocalDate.of(2017,1,1),LocalDate.of(2026,9,11),BigDecimal.ZERO,BigDecimal.ZERO);
  mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).with(csrf()).header("X-Watchlist-Account",owner).contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(oversized))).andExpect(status().isBadRequest());
  var response=mvc.perform(post("/api/v1/market/backtests").with(user(principal(owner))).with(csrf()).header("X-Watchlist-Account",owner).contentType(MediaType.APPLICATION_JSON).content(json))
   .andExpect(status().isAccepted()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.accountId").value(owner)).andReturn();
  var id=java.util.UUID.fromString(mapper.readTree(response.getResponse().getContentAsString()).get("id").asText());
  long deadline=System.nanoTime()+Duration.ofSeconds(10).toNanos();
  while(java.util.Set.of("COLLECTING","RUNNING").contains(service.get(id).status())&&System.nanoTime()<deadline)Thread.sleep(20);
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(owner))).header("X-Watchlist-Account",owner)).andExpect(status().isOk())
   .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.status").value("FAILED"))
   .andExpect(jsonPath("$.history.status").value("DISABLED")).andExpect(jsonPath("$.result").doesNotExist());
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(other))).header("X-Watchlist-Account",other)).andExpect(status().isNotFound());
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(other))).header("X-Watchlist-Account",owner)).andExpect(status().isConflict());
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(owner)))).andExpect(status().isBadRequest());
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(owner))).header("X-Watchlist-Account",other)).andExpect(status().isConflict());
  watchlist.change(owner,market,false);
  mvc.perform(get("/api/v1/market/backtests/"+id).with(user(principal(owner))).header("X-Watchlist-Account",owner)).andExpect(status().isNotFound());
  assertThat(jdbc.queryForObject("SELECT count(*) FROM market_candles WHERE symbol='KRW-ETH'",Integer.class)).isZero();
  assertThat(jdbc.queryForObject("SELECT count(*) FROM investment_decision",Integer.class)).isZero();
 }
}
