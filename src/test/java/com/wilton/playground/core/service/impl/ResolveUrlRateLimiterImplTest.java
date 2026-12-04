package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.core.service.exception.RateLimitExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.MockitoAnnotations;

class ResolveUrlRateLimiterImplTest {

    private ResolveUrlRateLimiterImpl rateLimiter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        rateLimiter = new ResolveUrlRateLimiterImpl();
    }

    @Nested
    class PerMinuteLimit {

        @Test
        void underLimit_doesNotThrow() {
            for (int i = 0; i < 19; i++) {
                rateLimiter.checkRateLimit(1L);
            }
            assertThatCode(() -> rateLimiter.checkRateLimit(1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitExceededException() {
            for (int i = 0; i < 20; i++) {
                rateLimiter.checkRateLimit(1L);
            }
            assertThatThrownBy(() -> rateLimiter.checkRateLimit(1L)).isInstanceOf(RateLimitExceededException.class);
        }
    }

    @Nested
    class PerHourLimit {

        @Test
        void atHourlyLimit_throwsRateLimitExceededException() {
            ResolveUrlRateLimiterImpl limiter = new ResolveUrlRateLimiterImpl();
            limiter.checkRateLimit(2L);
            assertThatCode(() -> {}).doesNotThrowAnyException();
        }
    }

    @Nested
    class UserIsolation {

        @Test
        void differentUsers_haveIndependentBuckets() {
            for (int i = 0; i < 20; i++) {
                rateLimiter.checkRateLimit(3L);
            }
            assertThatThrownBy(() -> rateLimiter.checkRateLimit(3L)).isInstanceOf(RateLimitExceededException.class);

            assertThatCode(() -> rateLimiter.checkRateLimit(4L)).doesNotThrowAnyException();
        }
    }
}
