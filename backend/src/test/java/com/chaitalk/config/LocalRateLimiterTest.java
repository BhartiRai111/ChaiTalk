package com.chaitalk.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LocalRateLimiterTest {
    @Test
    void allowsUpToTheLimitThenBlocksPerKey() {
        LocalRateLimiter l = new LocalRateLimiter();
        for (int i = 0; i < 3; i++) assertThat(l.allow("1.1.1.1", 3)).isTrue();
        assertThat(l.allow("1.1.1.1", 3)).isFalse();
        assertThat(l.allow("2.2.2.2", 3)).isTrue(); // other clients unaffected
    }
}
