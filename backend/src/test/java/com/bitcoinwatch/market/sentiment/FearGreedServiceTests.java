package com.bitcoinwatch.market.sentiment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.bitcoinwatch.market.MarketDataProperties;
import com.bitcoinwatch.market.environment.EnvironmentProperties;
import com.bitcoinwatch.market.history.HistoryRecorder;
import com.bitcoinwatch.market.history.MarketHistoryStore;

class FearGreedServiceTests {
    static class MutableClock extends Clock {
        volatile Instant now = FearGreedTests.NOW;
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
    private final FearGreedClient client = mock(FearGreedClient.class);
    private final HistoryRecorder history = mock(HistoryRecorder.class);
    private final MutableClock clock = new MutableClock();
    private FearGreedService service(boolean enabled) {
        var market = mock(MarketDataProperties.class); when(market.enabled()).thenReturn(true);
        var environment = mock(EnvironmentProperties.class); when(environment.enabled()).thenReturn(true);
        return new FearGreedService(client,history,clock,market,environment,enabled);
    }
    @Test void disabledNeverRestoresOrCallsProvider() {
        var s = service(false); s.start(); s.refresh(); assertThat(s.report().status()).isEqualTo("DISABLED");
        verifyNoInteractions(client,history); s.stop();
    }
    @Test void initialBackfillCommitsBeforePublishingThenCooldownIsSixHours() throws Exception {
        when(client.fetch()).thenReturn(FearGreedTests.snapshot(31));
        var s = service(true);
        try {
            s.start(); s.refresh(); // synchronized refresh serializes with scheduled startup.
            assertThat(s.report().status()).isEqualTo("READY");
            verify(history).sentiment(any(),eq(clock.now)); verify(client,times(1)).fetch();
            s.refresh(); verify(client,times(1)).fetch();
            clock.now=clock.now.plus(Duration.ofHours(6)); s.refresh(); verify(client,times(2)).fetch();
        } finally { s.stop(); }
    }
    @Test void restoreSurvivesSourceFailureAndRetriesAfterFifteenMinutes() throws Exception {
        when(history.restore("ALTERNATIVE_ME",FearGreedSnapshot.class)).thenReturn(Optional.of(
                new MarketHistoryStore.Restored<>(FearGreedTests.snapshot(31),clock.now,"SUCCESS")));
        when(client.fetch()).thenThrow(new java.io.IOException("offline")).thenReturn(FearGreedTests.snapshot(31));
        var s = service(true);
        try {
            s.start(); s.refresh(); assertThat(s.report().status()).isEqualTo("ERROR");
            assertThat(s.report().latest().value()).isEqualTo(70); assertThat(s.report().changes().getFirst().points()).isNull();
            verify(history).failure("ALTERNATIVE_ME",clock.now,false);
            s.refresh(); verify(client,times(1)).fetch();
            clock.now=clock.now.plus(Duration.ofMinutes(15)); s.refresh();
            assertThat(s.report().status()).isEqualTo("READY"); verify(client,times(2)).fetch();
        } finally { s.stop(); }
    }
    @Test void storageFailureNeverPublishesUncommittedSnapshot() throws Exception {
        when(client.fetch()).thenReturn(FearGreedTests.snapshot(31));
        doThrow(new HistoryRecorder.StorageFailure()).when(history).sentiment(any(),any());
        var s = service(true);
        try {
            s.start(); s.refresh(); assertThat(s.report().status()).isEqualTo("ERROR");
            assertThat(s.report().latest()).isNull(); verify(history).failure("ALTERNATIVE_ME",clock.now,true);
        } finally { s.stop(); }
    }
}
