package com.wilton.playground.core.service.impl;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import com.wilton.playground.core.repository.GameMediaRepository;
import com.wilton.playground.core.service.LinkSubmissionRateLimiter;
import com.wilton.playground.core.service.exception.RateLimitExceededException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;

class LinkSubmissionRateLimiterImplTest {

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
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq("user1"), eq(1L), any()))
                    .thenReturn(9L);
            when(gameMediaRepository.countLinksPerUserSince(eq("user1"), any())).thenReturn(0L);

            assertThatCode(() -> rateLimiter.checkRateLimit("user1", 1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitExceededException() {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq("user1"), eq(1L), any()))
                    .thenReturn(10L);

            assertThatThrownBy(() -> rateLimiter.checkRateLimit("user1", 1L))
                    .isInstanceOf(RateLimitExceededException.class);
        }
    }

    @Nested
    class PerUserDailyLimit {

        @Test
        void underLimit_doesNotThrow() {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq("user1"), eq(1L), any()))
                    .thenReturn(0L);
            when(gameMediaRepository.countLinksPerUserSince(eq("user1"), any())).thenReturn(29L);

            assertThatCode(() -> rateLimiter.checkRateLimit("user1", 1L)).doesNotThrowAnyException();
        }

        @Test
        void atLimit_throwsRateLimitExceededException() {
            when(gameMediaRepository.countLinksPerGamePerUserSince(eq("user1"), eq(1L), any()))
                    .thenReturn(0L);
            when(gameMediaRepository.countLinksPerUserSince(eq("user1"), any())).thenReturn(30L);

            assertThatThrownBy(() -> rateLimiter.checkRateLimit("user1", 1L))
                    .isInstanceOf(RateLimitExceededException.class);
        }
    }
}
