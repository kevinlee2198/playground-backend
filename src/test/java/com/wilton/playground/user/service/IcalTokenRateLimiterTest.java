package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import org.junit.jupiter.api.Test;

class IcalTokenRateLimiterTest {

    private final IcalTokenRateLimiter limiter = new IcalTokenRateLimiter();

    @Test
    void sixthRotationWithinAnHour_isRejected_otherUserUnaffected() {
        for (int i = 0; i < 5; i++) {
            limiter.tryConsumeOrThrow(1L);
        }

        assertThatThrownBy(() -> limiter.tryConsumeOrThrow(1L)).isInstanceOf(RateLimitedException.class);
        assertThatCode(() -> limiter.tryConsumeOrThrow(2L)).doesNotThrowAnyException();
    }
}
