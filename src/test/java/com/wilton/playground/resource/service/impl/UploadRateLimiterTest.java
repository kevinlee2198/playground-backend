package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import org.junit.jupiter.api.Test;

class UploadRateLimiterTest {

    private static void consume(UploadRateLimiter limiter, Long userId, int times) {
        for (int i = 0; i < times; i++) {
            limiter.consume(userId);
        }
    }

    @Test
    void underTheMinuteLimit_passes() {
        UploadRateLimiter limiter = new UploadRateLimiter(3, 100);

        assertThatCode(() -> consume(limiter, 1L, 3)).doesNotThrowAnyException();
    }

    @Test
    void overTheMinuteLimit_isRateLimited() {
        UploadRateLimiter limiter = new UploadRateLimiter(3, 100);
        consume(limiter, 1L, 3);

        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void overTheHourLimit_isRateLimited() {
        UploadRateLimiter limiter = new UploadRateLimiter(100, 3);
        consume(limiter, 1L, 3);

        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }

    @Test
    void usersHaveIndependentBuckets() {
        UploadRateLimiter limiter = new UploadRateLimiter(1, 100);
        limiter.consume(1L);

        assertThatCode(() -> limiter.consume(2L)).doesNotThrowAnyException();
    }

    @Test
    void defaultLimits_areThirtyPerMinute() {
        UploadRateLimiter limiter = new UploadRateLimiter();

        assertThatCode(() -> consume(limiter, 1L, 30)).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.consume(1L)).isInstanceOf(RateLimitedException.class);
    }
}
