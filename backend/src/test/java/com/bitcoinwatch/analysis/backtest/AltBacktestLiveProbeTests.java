package com.bitcoinwatch.analysis.backtest;

import static org.assertj.core.api.Assertions.*;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.candle.WatchlistDailyClient;
import com.bitcoinwatch.watchlist.WatchlistMarketClient;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/** Explicit operator-only public SOL probe. Disabled in every ordinary build; no live DB, account or private API. */
@EnabledIfSystemProperty(named="alt.backtest.live-probe",matches="true")
@SpringBootTest(properties={"app.market-data.enabled=false","app.candle-data.enabled=false","app.environment.enabled=false","app.derivatives.enabled=false","app.history-recovery.enabled=false","app.assistant.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:alt-backtest-live-probe;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class AltBacktestLiveProbeTests {
    @Autowired AltBacktestHistoryStore store;
    @Autowired WatchlistDailyClient candles;
    @Autowired WatchlistMarketClient markets;
    @Autowired MarketDataProperties settings;
    @Autowired Clock clock;
    @Autowired BacktestEngine engine;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Test void explicitPublicSolCollectionStorageAndSimulation() throws Exception {
        String provider=System.getProperty("alt.backtest.live-provider","BINANCE_SPOT");
        if(!Set.of("BINANCE_SPOT","UPBIT").contains(provider))throw new IllegalArgumentException("alt.backtest.live-provider must be BINANCE_SPOT or UPBIT");
        int days=Integer.parseInt(System.getProperty("alt.backtest.live-days","14"));
        if(days<14||days>366)throw new IllegalArgumentException("alt.backtest.live-days must be between 14 and 366");
        String symbol=provider.equals("UPBIT")?"KRW-SOL":"SOLUSDT";
        var enabled=new MarketDataProperties(true,settings.staleAfter(),settings.heartbeatInterval(),settings.connectTimeout(),settings.initialRetryDelay(),settings.maxRetryDelay(),settings.binance(),settings.upbit());
        var collector=new AltBacktestHistoryService(store,candles,markets,enabled,clock);
        LocalDate today=clock.instant().atZone(ZoneOffset.UTC).toLocalDate();
        var request=new BacktestEngine.Request(provider,symbol,"4h",today.minusDays(days),today.minusDays(1),new BigDecimal("0.05"),new BigDecimal("0.02"));
        var prepared=collector.prepare(request,clock.instant(),ignored->{});
        // Preserve v1 evidence artifacts: v2 reports always use their own versioned output directory.
        Path directory=Path.of("target","alt-backtest-live-probe",BacktestEngine.VERSION,provider+"-"+days);Files.createDirectories(directory);
        Files.writeString(directory.resolve("progress.json"),json.writeValueAsString(prepared.progress()));
        assertThat(prepared.progress().status()).isEqualTo("READY");
        assertThat(prepared.series().get("4h")).hasSizeGreaterThan(250);
        var report=engine.run(request,prepared.series(),prepared.asOf());
        Files.writeString(directory.resolve("report.json"),json.writeValueAsString(report));
        assertThat(report.status()).isEqualTo("RESEARCH_ONLY");
        assertThat(report.strategies()).hasSize(4);
        assertThat(report.version()).isEqualTo("btc-backtest-v2");assertThat(report.rangeVersion()).isEqualTo("range-rebound-v1");
        assertThat(report.evaluatedBars()).isPositive();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM market_candles WHERE provider=? AND symbol=?",Integer.class,provider,symbol)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM alt_backtest_candle WHERE provider=? AND symbol=?",Integer.class,provider,symbol)).isGreaterThan(500);
    }
}
