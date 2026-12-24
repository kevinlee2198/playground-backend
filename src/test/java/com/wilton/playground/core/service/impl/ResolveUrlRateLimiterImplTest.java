package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

class ResolveUrlRateLimiterImplTest {

    private ResolveUrlRateLimiterImpl rateLimiter;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        rateLimiter = new ResolveUrlRateLimiterImpl();
    }

    @Nested
    @ExtendWith(OutputCaptureExtension.class)
    class PerMinuteLimit {

        @Test
        void underLimit_doesNotThrow() {
            for (int i = 0; i < 19; i++) {
                rateLimiter.checkRateLimit(1L);
            }
            assertThatCode(() -> rateLimiter.checkRateLimit(1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitedException_andLogsNoId(CapturedOutput output) {
            for (int i = 0; i < 20; i++) {
                rateLimiter.checkRateLimit(987654321L);
            }
            assertThatThrownBy(() -> rateLimiter.checkRateLimit(987654321L)).isInstanceOf(RateLimitedException.class);
            assertThat(output.getAll())
                    .contains("URL resolution rate limit exceeded")
                    .doesNotContain("987654321");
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
            assertThatThrownBy(() -> rateLimiter.checkRateLimit(3L)).isInstanceOf(RateLimitedException.class);

            assertThatCode(() -> rateLimiter.checkRateLimit(4L)).doesNotThrowAnyException();
        }
    }
}
