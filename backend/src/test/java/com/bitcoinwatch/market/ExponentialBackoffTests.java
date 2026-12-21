package com.bitcoinwatch.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

class ExponentialBackoffTests {

    private final ExponentialBackoff backoff = new ExponentialBackoff(
            Duration.ofSeconds(1),
            Duration.ofSeconds(30)
    );

    @Test
    void doublesDelayAndCapsAtMaximum() {
        assertThat(backoff.delayForAttempt(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(backoff.delayForAttempt(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(backoff.delayForAttempt(3)).isEqualTo(Duration.ofSeconds(4));
        assertThat(backoff.delayForAttempt(6)).isEqualTo(Duration.ofSeconds(30));
        assertThat(backoff.delayForAttempt(100)).isEqualTo(Duration.ofSeconds(30));
    }
}
