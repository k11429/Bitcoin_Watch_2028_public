package com.bitcoinwatch.market.derivatives;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.bitcoinwatch.market.MarketDataProperties;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

class FundingQuoteServiceTests {
    static final Instant NOW = Instant.parse("2026-09-10T00:00:00Z");
    final FundingQuoteClient client = mock(FundingQuoteClient.class);
    final FundingQuoteStore store = mock(FundingQuoteStore.class);
    final FundingQuoteService service = new FundingQuoteService(client, store, mock(DerivativesProperties.class),
            mock(MarketDataProperties.class), Clock.fixed(NOW, ZoneOffset.UTC));
    final FundingQuote quote = new FundingQuote("BYBIT", NOW, NOW, "fixture", BigDecimal.ZERO, NOW.plusSeconds(3600), 480);
    void running() { ReflectionTestUtils.setField(service, "running", true); }
    @Test void successAndFailureShareTheAttemptIdentityAndStorageErrorClearsOnlyAfterSuccess() throws Exception {
        running(); when(client.fetch("BYBIT")).thenReturn(quote);
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture")).when(store).save(eq(quote), eq(NOW), anyString());
        service.refresh("BYBIT");
        var savedId = ArgumentCaptor.forClass(String.class);
        verify(store).save(eq(quote), eq(NOW), savedId.capture());
        verify(store).failure("BYBIT", NOW, "STORAGE_ERROR", savedId.getValue());
        assertThat(service.storageErrors()).containsEntry("BYBIT", "STORAGE_ERROR");
        assertThat(service.capture().get("BYBIT").status()).isEqualTo("STORAGE_ERROR");
        when(client.fetch("BYBIT")).thenThrow(new java.io.IOException("fixture"));
        service.refresh("BYBIT");
        assertThat(service.storageErrors()).containsKey("BYBIT");
        doReturn(quote).when(client).fetch("BYBIT"); doNothing().when(store).save(eq(quote), eq(NOW), anyString());
        service.refresh("BYBIT");
        assertThat(service.storageErrors()).isEmpty(); assertThat(service.capture().get("BYBIT").status()).isEqualTo("SUCCESS");
    }
    @Test void sourceFailureWithUnavailableStorageIsNotCountedAsADurableRecord() throws Exception {
        running(); when(client.fetch("BYBIT")).thenThrow(new java.io.IOException("fixture"));
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("fixture")).when(store).failure(eq("BYBIT"), eq(NOW), eq("SOURCE_ERROR"), anyString());
        service.refresh("BYBIT");
        verify(store, never()).save(any(), any(), any());
        assertThat(service.storageErrors()).containsKey("BYBIT"); assertThat(service.capture().get("BYBIT").status()).isEqualTo("STORAGE_ERROR");
    }
    @Test void stoppingInFlightDoesNotInventACompletedRunAndDisabledSourcesDoNotCollect() throws Exception {
        running(); when(client.fetch("BYBIT")).thenAnswer(invocation -> { service.stop(); return quote; });
        service.refresh("BYBIT"); verifyNoInteractions(store);
        reset(client); service.start();
        try { assertThat(service.capture().values()).allSatisfy(s -> assertThat(s.status()).isEqualTo("DISABLED")); verifyNoInteractions(client, store); }
        finally { service.stop(); }
    }
}
