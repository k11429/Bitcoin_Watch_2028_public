package com.bitcoinwatch.user.api;

import jakarta.validation.constraints.NotNull;

import com.bitcoinwatch.user.domain.AccountStatus;

public record ChangeUserStatusRequest(@NotNull AccountStatus status) {
}
