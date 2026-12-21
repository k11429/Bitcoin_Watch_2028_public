package com.bitcoinwatch.market.sentiment;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import com.bitcoinwatch.market.history.MarketHistoryStore;

@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false"})
@AutoConfigureMockMvc
class FearGreedApiTests {
    @Autowired MockMvc mvc;
    @Autowired MarketHistoryStore store;
    @Autowired JdbcTemplate jdbc;
    @Autowired Clock clock;
    @Test void endpointRequiresExistingAuthentication() throws Exception {
        mvc.perform(get("/api/v1/market/crypto-sentiment")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/market/crypto-sentiment").with(user("viewer").roles("USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DISABLED"))
                .andExpect(jsonPath("$.includedInRegime").value(false)).andExpect(jsonPath("$.historicalReplayEligible").value(false))
                .andExpect(jsonPath("$.changes.length()").value(3));
    }
    @Test @Transactional void persistenceIsIdempotentRevisionsRetainedAndOldDatesNotBackdatedAsReceived() {
        var now = clock.instant().minusSeconds(5); var at = now.minus(Duration.ofDays(30));
        var snapshot = new FearGreedSnapshot(now,List.of(new FearGreedSnapshot.Point(at,35,"Fear")));
        store.saveSentiment(snapshot,now); store.saveSentiment(snapshot,now);
        var points = store.observations("FEAR_GREED","ALTERNATIVE_ME","BTC",at.minusSeconds(1),now,now,100);
        assertThat(points).hasSize(1); assertThat(points.getFirst().revision()).isEqualTo(1);
        assertThat(points.getFirst().firstReceivedAt()).isAfter(at);
        assertThat(points.getFirst().publishedAt()).isNull();
        assertThat(store.observations("FEAR_GREED","ALTERNATIVE_ME","BTC",at.minusSeconds(1),at,at,100)).isEmpty();
        var later = now.plusSeconds(1);
        store.saveSentiment(new FearGreedSnapshot(later,List.of(new FearGreedSnapshot.Point(at,36,"Fear"))),later);
        assertThat(store.observations("FEAR_GREED","ALTERNATIVE_ME","BTC",at.minusSeconds(1),later,later,100).getFirst().revision()).isEqualTo(2);
        assertThat(store.restore("ALTERNATIVE_ME",FearGreedSnapshot.class).orElseThrow().snapshot().points().getFirst().value()).isEqualTo(36);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM market_observation_version WHERE provider='ALTERNATIVE_ME'",Integer.class)).isEqualTo(2);
    }
}
