package com.bitcoinwatch.user.api;

import com.bitcoinwatch.user.domain.UserAccount;

public record AuthUserResponse(
        Long id,
        String username,
        String displayName,
        String role,
        String status,
        boolean mustChangePassword
) {
    public static AuthUserResponse from(UserAccount account) {
        return new AuthUserResponse(
                account.getId(),
                account.getUsername(),
                account.getDisplayName(),
                account.getRole().name(),
                account.getStatus().name(),
                account.isMustChangePassword()
        );
    }
}
