package com.wilton.playground.league.shared.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.wilton.playground.league.exception.RateLimitException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class LeagueRateLimiterTest {

    private final LeagueRateLimiter rateLimiter = new LeagueRateLimiter();

    @Test
    void tryConsumeOrThrow_whenExhausted_logsTheActionButNoId(CapturedOutput output) {
        String key = "disputeGameResult:game-4711:user-4712";
        rateLimiter.tryConsumeOrThrow(key, 1);

        assertThatThrownBy(() -> rateLimiter.tryConsumeOrThrow(key, 1))
                .isInstanceOf(RateLimitException.class)
                .hasMessage("Rate limit exceeded for disputeGameResult");

        assertThat(output.getAll())
                .contains("Rate limit exhausted for disputeGameResult (retry after ")
                .doesNotContain("4711", "4712");
    }
}
