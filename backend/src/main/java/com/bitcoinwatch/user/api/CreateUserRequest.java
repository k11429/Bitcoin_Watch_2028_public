package com.bitcoinwatch.user.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.bitcoinwatch.user.domain.UserRole;

public record CreateUserRequest(
        @NotBlank @Size(min = 3, max = 50) String username,
        @Email @Size(max = 255) String email,
        @NotBlank @Size(max = 100) String displayName,
        @NotBlank String password,
        @NotNull UserRole role
) {
}
