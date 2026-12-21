package com.bitcoinwatch.market.environment;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("app.environment")
public record EnvironmentProperties(boolean enabled, boolean fredEnabled, boolean coingeckoEnabled,
        boolean coinmetricsEnabled, String coingeckoDemoKey) {
    public EnvironmentProperties { coingeckoDemoKey = coingeckoDemoKey == null ? "" : coingeckoDemoKey.trim(); }
    // Configuration records must not leak an optional key through generated toString().
    @Override public String toString() { return "EnvironmentProperties[enabled=" + enabled + ", credentials=REDACTED]"; }
}
