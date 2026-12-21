package com.bitcoinwatch.market.environment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.environment.EnvironmentSnapshot.Point;
import com.bitcoinwatch.market.history.HistoryRecorder;

class EnvironmentServiceTests {
    @Test void demoKeySchedulesThirtyMinutesWithoutWaitingInRealTime() {
        var scheduler = mock(java.util.concurrent.ScheduledExecutorService.class);
        var market = mock(MarketDataProperties.class); when(market.enabled()).thenReturn(true);
        try (var executors = mockStatic(java.util.concurrent.Executors.class)) {
            executors.when(() -> java.util.concurrent.Executors.newScheduledThreadPool(eq(4), any(java.util.concurrent.ThreadFactory.class))).thenReturn(scheduler);
            var service = new EnvironmentService(mock(EnvironmentClient.class), new EnvironmentEngine(),
                    new EnvironmentProperties(true,false,true,false,"demo-test-key"), Clock.systemUTC(), market, mock(HistoryRecorder.class));
            try {
                service.start(); service.start();
                verify(scheduler, times(1)).scheduleWithFixedDelay(any(Runnable.class), eq(0L), eq(30L), eq(java.util.concurrent.TimeUnit.MINUTES));
                verify(scheduler, never()).execute(any(Runnable.class));
            } finally { service.stop(); }
            verify(scheduler).shutdownNow();
        }
    }
    @Test void manualRefreshHasGlobalCooldownAndStopPreventsRequests() throws Exception {
        var now = new AtomicReference<>(Instant.parse("2026-09-08T12:00:00Z"));
        Clock clock = new Clock() {
            public ZoneId getZone() { return ZoneOffset.UTC; }
            public Clock withZone(ZoneId zone) { return this; }
            public Instant instant() { return now.get(); }
        };
        var client = mock(EnvironmentClient.class);
        when(client.fetch("COINGECKO")).thenAnswer(invocation -> new EnvironmentSnapshot("COINGECKO", now.get(), Map.of()));
        var market = mock(MarketDataProperties.class); when(market.enabled()).thenReturn(true);
        var service = new EnvironmentService(client, new EnvironmentEngine(), new EnvironmentProperties(true, false, true, false, ""), clock, market, mock(HistoryRecorder.class));
        try {
            service.start(); service.start();
            verify(client, timeout(1000).times(1)).fetch("COINGECKO");
            assertThat(service.refreshMarket()).isFalse();
            now.set(now.get().plusSeconds(899)); assertThat(service.refreshMarket()).isFalse();
            now.set(now.get().plusSeconds(1)); assertThat(service.refreshMarket()).isTrue();
            assertThat(service.refreshMarket()).isFalse();
            verify(client, timeout(1000).times(2)).fetch("COINGECKO");
        } finally { service.stop(); }
        assertThat(service.isRunning()).isFalse(); assertThat(service.refreshMarket()).isFalse();
    }
    @Test void failureRetainsSnapshotButExcludesItAndRedactsException() throws Exception {
        Instant now = Instant.parse("2026-09-08T12:00:00Z");
        var client = mock(EnvironmentClient.class);
        var snapshot = new EnvironmentSnapshot("COINGECKO", now, Map.of("BTC_DOMINANCE", List.of(new Point(now, now, BigDecimal.valueOf(60)))));
        when(client.fetch("COINGECKO")).thenReturn(snapshot).thenThrow(new IOException("secret-header-value")).thenReturn(snapshot);
        var market = mock(MarketDataProperties.class); when(market.enabled()).thenReturn(true);
        var service = new EnvironmentService(client, new EnvironmentEngine(), new EnvironmentProperties(true, false, true, false, ""), Clock.fixed(now, ZoneOffset.UTC), market, mock(HistoryRecorder.class));
        try {
            service.start(); verify(client, timeout(1000)).fetch("COINGECKO");
            // Provider lock waits for the initial success to publish before the explicit failure.
            service.refresh("COINGECKO");
            var metric = service.context().domains().get(1).metrics().getFirst();
            assertThat(metric.status()).isEqualTo("ERROR"); assertThat(metric.value()).isEqualByComparingTo("60");
            assertThat(metric.warnings().toString()).doesNotContain("secret-header-value");
            service.refresh("COINGECKO");
            assertThat(service.context().domains().get(1).metrics().getFirst().status()).isEqualTo("READY");
        } finally { service.stop(); }
    }
}
