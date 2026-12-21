package com.bitcoinwatch.market;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.ScheduledExecutorService;

import org.junit.jupiter.api.Test;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MarketDashboardWebSocketHandlerTests {

    @Test
    void sendsCurrentSnapshotAsSoonAsBrowserConnects() throws Exception {
        MarketDataRegistry registry = mock(MarketDataRegistry.class);
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        ScheduledExecutorService scheduler = mock(ScheduledExecutorService.class);
        WebSocketSession session = mock(WebSocketSession.class);
        Instant now = Instant.parse("2026-09-08T02:00:00Z");

        when(registry.latestTickers()).thenReturn(List.of());
        when(registry.providerStatuses()).thenReturn(List.of());
        when(objectMapper.writeValueAsString(any(MarketOverviewResponse.class)))
                .thenReturn("{\"generatedAt\":\"2026-09-08T02:00:00Z\",\"tickers\":[],\"providers\":[]}");
        when(session.getId()).thenReturn("browser-1");
        when(session.isOpen()).thenReturn(true);

        MarketDashboardWebSocketHandler handler = new MarketDashboardWebSocketHandler(
                registry,
                Clock.fixed(now, ZoneOffset.UTC),
                objectMapper,
                scheduler
        );

        handler.afterConnectionEstablished(session);

        verify(session).sendMessage(new TextMessage(
                "{\"generatedAt\":\"2026-09-08T02:00:00Z\",\"tickers\":[],\"providers\":[]}"
        ));
        assertThat(handler.isRunning()).isFalse();
    }
}
