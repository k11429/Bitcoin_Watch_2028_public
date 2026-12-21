package com.bitcoinwatch.market.candle;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.bitcoinwatch.market.candle.UpbitCandleCloseVerifierTests.*;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class CandleRecoveryControllerTests {
    final CandleRecoveryStore store=mock(CandleRecoveryStore.class);
    final CandleHistoryRecovery recovery=mock(CandleHistoryRecovery.class);
    final CandleRecoveryController controller=new CandleRecoveryController(store,Clock.fixed(NOW,ZoneOffset.UTC),recovery,
            properties(List.of(CandleTimeframe.MINUTE_1,CandleTimeframe.MONTH_1)),market());

    @Test void exposesActualEnabledRunningAndConfiguredScopesWithoutStartingAnyWork() {
        when(recovery.isEnabled()).thenReturn(true); when(recovery.isRunning()).thenReturn(true);
        var result=controller.status();
        assertThat(result.enabled()).isTrue(); assertThat(result.running()).isTrue(); assertThat(result.storageUnavailable()).isFalse();
        assertThat(result.generatedAt()).isEqualTo(NOW);
        assertThat(result.configuredSeries()).hasSize(4);
        assertThat(result.tickerStaleAfterMillis()).isEqualTo(market().staleAfter().toMillis());
        verify(recovery,never()).start(); verify(recovery,never()).reconcile();
        verify(store).states(); verify(store).gaps(); verifyNoMoreInteractions(store);
    }
    @Test void disabledAndStoppedAreNotInferredFromOldStoredResults() {
        var disabled=controller.status(); assertThat(disabled.enabled()).isFalse(); assertThat(disabled.running()).isFalse();
        when(recovery.isEnabled()).thenReturn(true);
        var stopped=controller.status(); assertThat(stopped.enabled()).isTrue(); assertThat(stopped.running()).isFalse();
    }
    @Test void databaseFailureReturnsExplicitUnavailableWithoutErrorDetails() {
        when(recovery.isEnabled()).thenReturn(true); when(recovery.isRunning()).thenReturn(true);
        when(store.states()).thenThrow(new DataAccessResourceFailureException("not-for-client sensitive DB detail"));
        var result=controller.status();
        assertThat(result.storageUnavailable()).isTrue(); assertThat(result.states()).isEmpty(); assertThat(result.gaps()).isEmpty();
        assertThat(result.configuredSeries()).hasSize(4); assertThat(result.toString()).doesNotContain("sensitive DB detail");
    }
    @Test void gapReadFailureNeverReturnsHealthyStatesWithAnEmptyGapList() {
        when(store.gaps()).thenThrow(new DataAccessResourceFailureException("unavailable"));
        var result=controller.status(); assertThat(result.storageUnavailable()).isTrue(); assertThat(result.states()).isEmpty();
    }
}
