package com.bitcoinwatch.market;

import java.time.Duration;
import java.util.Objects;

final class ExponentialBackoff {

    private final Duration initialDelay;
    private final Duration maxDelay;

    ExponentialBackoff(Duration initialDelay, Duration maxDelay) {
        this.initialDelay = requirePositive(initialDelay, "initialDelay");
        this.maxDelay = requirePositive(maxDelay, "maxDelay");
        if (initialDelay.compareTo(maxDelay) > 0) {
            throw new IllegalArgumentException("initialDelay must not exceed maxDelay");
        }
    }

    Duration delayForAttempt(int attempt) {
        if (attempt <= 1) {
            return initialDelay;
        }
        long initialMillis = initialDelay.toMillis();
        long maxMillis = maxDelay.toMillis();
        int shift = Math.min(attempt - 1, 62);
        long multiplier = 1L << Math.min(shift, 30);
        long candidate;
        try {
            candidate = Math.multiplyExact(initialMillis, multiplier);
        } catch (ArithmeticException ignored) {
            candidate = maxMillis;
        }
        return Duration.ofMillis(Math.min(candidate, maxMillis));
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }
}
