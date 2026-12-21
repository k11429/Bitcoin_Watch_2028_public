package com.bitcoinwatch.security;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.security")
public record SecurityProperties(
        int bcryptStrength,
        int maxFailedAttempts,
        Duration lockDuration,
        BootstrapAdmin bootstrapAdmin
) {
    public record BootstrapAdmin(String username, String password, String displayName) {
    }
}
