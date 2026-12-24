package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import io.github.bucket4j.TimeMeter;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class ResolveUrlRateLimiterImplTest {

    private ManualTime time;
    private ResolveUrlRateLimiterImpl rateLimiter;

    @BeforeEach
    void setUp() {
        time = new ManualTime();
        rateLimiter = new ResolveUrlRateLimiterImpl(time);
    }

    private void check(long userId, int times) {
        for (int i = 0; i < times; i++) {
            rateLimiter.checkRateLimit(userId);
        }
    }

    @Nested
    class PerMinuteLimit {

        @Test
        void underLimit_doesNotThrow() {
            assertThatCode(() -> check(1L, 20)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitedException() {
            check(1L, 20);

            assertThatThrownBy(() -> check(1L, 1)).isInstanceOf(RateLimitedException.class);
        }

        @Test
        void aMinuteLater_doesNotThrow() {
            check(1L, 20);
            time.pass(Duration.ofMinutes(1));

            assertThatCode(() -> check(1L, 20)).doesNotThrowAnyException();
        }
    }

    @Nested
    class PerHourLimit {

        @Test
        void atLimit_throwsRateLimitedException_thoughTheMinuteAllowsMore() {
            for (int minute = 0; minute < 5; minute++) {
                check(1L, 20);
                time.pass(Duration.ofMinutes(1));
            }

            assertThatThrownBy(() -> check(1L, 20)).isInstanceOf(RateLimitedException.class);
        }
    }

    @Nested
    class UserIsolation {

        @Test
        void differentUsers_haveIndependentBuckets() {
            check(3L, 20);
            assertThatThrownBy(() -> check(3L, 1)).isInstanceOf(RateLimitedException.class);

            assertThatCode(() -> check(4L, 1)).doesNotThrowAnyException();
        }
    }

    private static class ManualTime implements TimeMeter {

        private long nanos;

        void pass(Duration duration) {
            nanos += duration.toNanos();
        }

        @Override
        public long currentTimeNanos() {
            return nanos;
        }

        @Override
        public boolean isWallClockBased() {
            return false;
        }
    }
}
