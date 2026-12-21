package com.bitcoinwatch.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

class ProviderHealthTrackerTests {

    private static final Instant NOW = Instant.parse("2026-09-08T00:00:00Z");

    @Test
    void distinguishesLiveAndStaleData() {
        ProviderHealthTracker tracker = new ProviderHealthTracker(
                MarketDataProviderId.BINANCE_SPOT,
                "BTCUSDT",
                true,
                Duration.ofSeconds(15),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        tracker.connected();
        tracker.received(NOW.minusMillis(250), MarketDataTransport.WEBSOCKET);

        ProviderStatus live = tracker.snapshot(NOW.plusSeconds(10));
        ProviderStatus stale = tracker.snapshot(NOW.plusSeconds(16));

        assertThat(live.state()).isEqualTo(ProviderConnectionState.LIVE);
        assertThat(live.stale()).isFalse();
        assertThat(stale.state()).isEqualTo(ProviderConnectionState.STALE);
        assertThat(stale.stale()).isTrue();
        assertThat(stale.dataAgeMillis()).isEqualTo(16_000);
    }

    @Test
    void reportsFailureWithoutThrowingItToConsumers() {
        ProviderHealthTracker tracker = new ProviderHealthTracker(
                MarketDataProviderId.UPBIT,
                "KRW-BTC",
                true,
                Duration.ofSeconds(15),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        tracker.reconnectScheduled(3, NOW.plusSeconds(4), new IllegalStateException("network unavailable"));
        ProviderStatus status = tracker.snapshot();

        assertThat(status.state()).isEqualTo(ProviderConnectionState.DEGRADED);
        assertThat(status.connected()).isFalse();
        assertThat(status.reconnectAttempts()).isEqualTo(3);
        assertThat(status.lastError()).contains("network unavailable");
    }
}
