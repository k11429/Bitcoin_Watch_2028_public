package com.bitcoinwatch.user.api;

import java.time.Instant;

import com.bitcoinwatch.user.domain.UserAccount;

public record AdminUserResponse(
        Long id,
        String username,
        String email,
        String displayName,
        String role,
        String status,
        int failedLoginCount,
        Instant lockedUntil,
        Instant lastLoginAt,
        Instant createdAt
) {
    public static AdminUserResponse from(UserAccount account) {
        return new AdminUserResponse(
                account.getId(),
                account.getUsername(),
                account.getEmail(),
                account.getDisplayName(),
                account.getRole().name(),
                account.getStatus().name(),
                account.getFailedLoginCount(),
                account.getLockedUntil(),
                account.getLastLoginAt(),
                account.getCreatedAt()
        );
    }
}
