package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class LinkSubmissionRateLimiterImplTest {

    private static final long USER_ID = 987654321L;
    private static final long GAME_ID = 123456789L;

    private LinkSubmissionRateLimiter rateLimiter;

    @Mock
    private GameMediaRepository gameMediaRepository;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        rateLimiter = new LinkSubmissionRateLimiterImpl(gameMediaRepository);
    }

    @Nested
    class PerGamePerUserHourlyLimit {

        @Test
        void underLimit_doesNotThrow() {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq(1L), eq(1L), any()))
                    .thenReturn(9L);
            when(gameMediaRepository.countLinksPerUserSince(eq(1L), any())).thenReturn(0L);

            assertThatCode(() -> rateLimiter.checkRateLimit(1L, 1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitedException_andLogsNoId(CapturedOutput output) {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq(USER_ID), eq(GAME_ID), any()))
                    .thenReturn(10L);

            assertThatThrownBy(() -> rateLimiter.checkRateLimit(USER_ID, GAME_ID))
                    .isInstanceOf(RateLimitedException.class);
            assertThat(output.getAll())
                    .contains("Per-game hourly link submission rate limit exceeded")
                    .doesNotContain("987654321", "123456789");
        }
    }

    @Nested
    class PerUserDailyLimit {

        @Test
        void underLimit_doesNotThrow() {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq(1L), eq(1L), any()))
                    .thenReturn(0L);
            when(gameMediaRepository.countLinksPerUserSince(eq(1L), any())).thenReturn(29L);

            assertThatCode(() -> rateLimiter.checkRateLimit(1L, 1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitedException_andLogsNoId(CapturedOutput output) {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq(USER_ID), eq(GAME_ID), any()))
                    .thenReturn(0L);
            when(gameMediaRepository.countLinksPerUserSince(eq(USER_ID), any())).thenReturn(30L);

            assertThatThrownBy(() -> rateLimiter.checkRateLimit(USER_ID, GAME_ID))
                    .isInstanceOf(RateLimitedException.class);
            assertThat(output.getAll())
                    .contains("Daily link submission rate limit exceeded")
                    .doesNotContain("987654321", "123456789");
        }
    }
}
