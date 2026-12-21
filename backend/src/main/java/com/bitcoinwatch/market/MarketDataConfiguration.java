package com.bitcoinwatch.market;

import java.net.http.HttpClient;
import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.bitcoinwatch.market.candle.CandleDataProperties;

@Configuration
@EnableConfigurationProperties({MarketDataProperties.class, CandleDataProperties.class})
class MarketDataConfiguration {

    @Bean
    Clock marketDataClock() {
        return Clock.systemUTC();
    }

    @Bean
    HttpClient marketDataHttpClient(MarketDataProperties properties) {
        return HttpClient.newBuilder()
                .connectTimeout(properties.connectTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    @Bean(destroyMethod = "shutdownNow")
    ScheduledExecutorService marketDataScheduler() {
        return Executors.newScheduledThreadPool(
                4,
                Thread.ofPlatform().daemon().name("market-data-", 0).factory()
        );
    }
}
