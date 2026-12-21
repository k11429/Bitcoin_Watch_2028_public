package com.bitcoinwatch.market.derivatives;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.derivatives")
public record DerivativesProperties(boolean enabled, boolean binanceEnabled, boolean bybitEnabled,
        Duration pollInterval, Duration staleAfter, Duration requestTimeout, URI binanceBaseUri, URI bybitBaseUri) {
    public DerivativesProperties {
        if (pollInterval == null || pollInterval.compareTo(Duration.ofSeconds(30)) < 0
                || staleAfter == null || staleAfter.compareTo(pollInterval) < 0
                || requestTimeout == null || requestTimeout.isNegative() || requestTimeout.isZero())
            throw new IllegalArgumentException("파생시장 수집/신선도 설정을 확인하세요.");
        for (URI uri : new URI[]{binanceBaseUri, bybitBaseUri}) {
            if (uri == null || !"https".equals(uri.getScheme()) || uri.getHost() == null)
                throw new IllegalArgumentException("파생시장 주소는 HTTPS여야 합니다.");
        }
    }
}
