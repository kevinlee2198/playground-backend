package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.common.exception.RateLimitedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class LeagueRateLimiterTest {

    private final LeagueRateLimiter rateLimiter = new LeagueRateLimiter();

    @Test
    void tryConsumeOrThrow_whenExhausted_logsTheActionButNoId(CapturedOutput output) {
        String key = "reportGameIssue:game-4711:user-4712";
        rateLimiter.tryConsumeOrThrow(key, 3);

        assertThatThrownBy(() -> rateLimiter.tryConsumeOrThrow(key, 1))
                .isInstanceOf(RateLimitedException.class)
                .hasMessage("Rate limit exceeded for reportGameIssue");

        assertThat(output.getAll())
                .contains("Rate limit exhausted for reportGameIssue (retry after ")
                .doesNotContain("4711", "4712");
    }
}
