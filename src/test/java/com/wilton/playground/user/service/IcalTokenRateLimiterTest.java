package com.wilton.playground.user.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.user.exception.IcalTokenRateLimitException;
import org.junit.jupiter.api.Test;

class IcalTokenRateLimiterTest {

    private final IcalTokenRateLimiter limiter = new IcalTokenRateLimiter();

    @Test
    void sixthRotationWithinAnHour_isRejected_otherUserUnaffected() {
        for (int i = 0; i < 5; i++) {
            limiter.tryConsumeOrThrow(1L);
        }

        assertThatThrownBy(() -> limiter.tryConsumeOrThrow(1L))
                .isInstanceOfSatisfying(
                        IcalTokenRateLimitException.class,
                        e -> assertThat(e.getRetryAfterNanos()).isPositive());
        assertThatCode(() -> limiter.tryConsumeOrThrow(2L)).doesNotThrowAnyException();
    }
}
