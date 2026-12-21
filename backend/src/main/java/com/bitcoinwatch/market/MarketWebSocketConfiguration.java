package com.bitcoinwatch.market;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class MarketWebSocketConfiguration implements WebSocketConfigurer {

    private final MarketDashboardWebSocketHandler handler;
    private final String[] allowedOrigins;

    public MarketWebSocketConfiguration(
            MarketDashboardWebSocketHandler handler,
            @Value("${app.market-websocket.allowed-origins:}") String[] allowedOrigins
    ) {
        this.handler = handler;
        this.allowedOrigins = allowedOrigins;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/v1/market").setAllowedOrigins(allowedOrigins);
    }
}
