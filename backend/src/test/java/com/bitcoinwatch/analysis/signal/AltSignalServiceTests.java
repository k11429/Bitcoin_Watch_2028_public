package com.bitcoinwatch.analysis.signal;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.*;
import com.bitcoinwatch.watchlist.*;
import com.bitcoinwatch.analysis.regime.CompositeRegimeService;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import tools.jackson.databind.json.JsonMapper;

class AltSignalServiceTests {
    final SignalEngineTests fixture = new SignalEngineTests();
    final AltSignalPolicyTests guard = new AltSignalPolicyTests();
    final WatchlistDailyClient candles = mock(WatchlistDailyClient.class);
    final WatchlistMarketClient client = mock(WatchlistMarketClient.class);
    final WatchlistMarketService markets = mock(WatchlistMarketService.class);
    final CompositeRegimeService regimes = mock(CompositeRegimeService.class);
    final MarketDataProperties settings = mock(MarketDataProperties.class);
    final JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:alt-cache-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
    final WatchlistCatalog.Market market = WatchlistCatalog.find("UPBIT", "KRW-LINK");
    void prepare() throws Exception {
        jdbc.execute("CREATE TABLE watchlist_market_cache(market_key VARCHAR(60) PRIMARY KEY,payload_json TEXT NOT NULL,stored_at TIMESTAMP NOT NULL)");
        when(settings.enabled()).thenReturn(true);
        when(client.listings(market.provider())).thenReturn(new WatchlistMarketClient.Listings(Set.of(market.symbol()), SignalEngineTests.AT, List.of(market), Set.of()));
        when(markets.view(market)).thenReturn(guard.view("READY", "2", "10000"));
        when(markets.view(market.benchmark())).thenReturn(guard.view("READY", "0", "1000000"));
        when(regimes.context()).thenReturn(fixture.regime("READY", "NO_ELEVATED_FLAG"));
    }
    AltSignalService service(Instant at) {
        return new AltSignalService(candles, client, markets, regimes, fixture.engine, guard.policy, settings, jdbc,
                JsonMapper.builder().build(), Clock.fixed(at, ZoneOffset.UTC));
    }
    List<CandleData> bars() {
        return fixture.bars().stream().map(b -> new CandleData(market.provider(), market.symbol(), CandleTimeframe.HOUR_4, b.prices().openTime(), b.closeTime(),
                b.prices().open(), b.prices().high(), b.prices().low(), b.prices().close(), b.prices().volume(), BigDecimal.TEN, b.closed(), CandleSource.REST, b.receivedAt(), b.receivedAt())).toList();
    }
    AltSignalService.View awaitFinished(AltSignalService service) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        var view = service.view(market);
        while ((view.refreshing() || view.status().equals("LOADING")) && System.nanoTime() < until) { Thread.sleep(10); view = service.view(market); }
        assertThat(view.refreshing()).isFalse(); return view;
    }
    @Test void coalescesConcurrentDemandAndPersistsOnlyDedicatedSignalCache() throws Exception {
        prepare(); var release = new CountDownLatch(1);
        when(candles.signalBars(market.provider(), market.symbol(), SignalEngineTests.AT)).thenAnswer(i -> {
            if (!release.await(3, TimeUnit.SECONDS)) throw new java.io.IOException("fixture timeout"); return bars();
        });
        var service = service(SignalEngineTests.AT);
        try {
            for (int i = 0; i < 10; i++) service.prepare(market);
            assertThat(service.view(market).result().score()).isNull();
            release.countDown();
            var ready = awaitFinished(service);
            assertThat(ready.status()).isEqualTo("READY"); assertThat(ready.candleCount()).isEqualTo(200);
            assertThat(ready.result().score()).isNotNull();
            verify(candles, times(1)).signalBars(market.provider(), market.symbol(), SignalEngineTests.AT);
            assertThat(jdbc.queryForList("SELECT market_key FROM watchlist_market_cache", String.class)).containsExactly("SIGNAL:UPBIT:KRW-LINK");
        } finally { release.countDown(); service.close(); }
    }
    @Test void restartRetainsPersistedHistoryButAWeekOldCacheAndFailedSourceCannotScore() throws Exception {
        prepare(); when(candles.signalBars(market.provider(), market.symbol(), SignalEngineTests.AT)).thenReturn(bars());
        var first = service(SignalEngineTests.AT);
        try { assertThat(awaitFinished(first).candleCount()).isEqualTo(200); } finally { first.close(); }
        Instant later = SignalEngineTests.AT.plusSeconds(7L * 86400);
        when(candles.signalBars(market.provider(), market.symbol(), later)).thenThrow(new java.io.IOException("fixture outage"));
        var resumed = service(later);
        try {
            var view = awaitFinished(resumed);
            assertThat(view.status()).isEqualTo("SOURCE_UNAVAILABLE"); assertThat(view.candleCount()).isEqualTo(200);
            assertThat(view.fetchedAt()).isEqualTo(SignalEngineTests.AT);
            assertThat(view.result().state()).isEqualTo("HELD"); assertThat(view.result().score()).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM watchlist_market_cache", Integer.class)).isEqualTo(1);
        } finally { resumed.close(); }
    }
}
