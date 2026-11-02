package com.wilton.playground.resource.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.wilton.playground.resource.service.exception.UploadRateLimitException;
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
    void overTheMinuteLimit_throwsWithRetryAfterAtLeastOneSecond() {
        UploadRateLimiter limiter = new UploadRateLimiter(3, 100);
        consume(limiter, 1L, 3);

        UploadRateLimitException thrown =
                catchThrowableOfType(UploadRateLimitException.class, () -> limiter.consume(1L));

        assertThat(thrown).isNotNull();
        assertThat(thrown.getRetryAfterSeconds()).isGreaterThanOrEqualTo(1);
        assertThat(thrown).hasMessage("You are requesting uploads too quickly. Please try again shortly.");
    }

    @Test
    void overTheHourLimit_throwsWithRetryAfterFromTheHourBand() {
        UploadRateLimiter limiter = new UploadRateLimiter(100, 3);
        consume(limiter, 1L, 3);

        UploadRateLimitException thrown =
                catchThrowableOfType(UploadRateLimitException.class, () -> limiter.consume(1L));

        assertThat(thrown).isNotNull();
        // 3 tokens refill over an hour, so one token takes about 1,200 seconds; the minute band would say 1.
        assertThat(thrown.getRetryAfterSeconds()).isBetween(1_000, 1_200);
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
        assertThat(catchThrowableOfType(UploadRateLimitException.class, () -> limiter.consume(1L)))
                .isNotNull();
    }
}
