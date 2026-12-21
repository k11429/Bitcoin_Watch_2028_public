package com.bitcoinwatch.market;

import java.util.Arrays;
import java.util.HashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistration;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class MarketWebSocketConfigurationTests {
    private final MarketDashboardWebSocketHandler handler = mock(MarketDashboardWebSocketHandler.class);

    private OriginHandshakeInterceptor configuredInterceptor(String... origins) {
        WebSocketHandlerRegistry registry = mock(WebSocketHandlerRegistry.class);
        WebSocketHandlerRegistration registration = mock(WebSocketHandlerRegistration.class);
        when(registry.addHandler(handler, "/ws/v1/market")).thenReturn(registration);
        new MarketWebSocketConfiguration(handler, origins).registerWebSocketHandlers(registry);
        ArgumentCaptor<String[]> allowed = ArgumentCaptor.forClass(String[].class);
        verify(registration).setAllowedOrigins(allowed.capture());
        return new OriginHandshakeInterceptor(Arrays.asList(allowed.getValue()));
    }

    private boolean accepts(OriginHandshakeInterceptor interceptor, String origin) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/v1/market");
        request.setServerName("localhost");
        request.setServerPort(8080);
        request.addHeader("Origin", origin);
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean accepted = interceptor.beforeHandshake(new ServletServerHttpRequest(request),
                new ServletServerHttpResponse(response), handler, new HashMap<>());
        if (!accepted) assertThat(response.getStatus()).isEqualTo(403);
        return accepted;
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:5173", "http://localhost:5173", "http://localhost:8080"})
    void permitsOnlyConfiguredLocalFrontendsAndSameOrigin(String origin) throws Exception {
        assertThat(accepts(configuredInterceptor("http://127.0.0.1:5173", "http://localhost:5173"), origin)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://untrusted.example", "http://localhost:5174", "http://localhost.evil.example:5173", "null"})
    void rejectsUnlistedOrigins(String origin) throws Exception {
        assertThat(accepts(configuredInterceptor("http://127.0.0.1:5173", "http://localhost:5173"), origin)).isFalse();
    }

    @Test
    void unconfiguredDeploymentRetainsSameOriginPolicy() throws Exception {
        assertThat(accepts(configuredInterceptor(), "http://localhost:8080")).isTrue();
        assertThat(accepts(configuredInterceptor(), "http://127.0.0.1:5173")).isFalse();
    }
}
