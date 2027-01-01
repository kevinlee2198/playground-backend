package com.wilton.playground.core.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class UnansweredScoresTest {

    private static final Instant SENT = Instant.parse("2026-05-05T21:10:00Z");

    private final Game game = new Game();
    private final GameResult result = new GameResult(1L);

    @BeforeEach
    void aScoreThatWaits() {
        result.report(2L, 3L, SENT);
    }

    @Test
    void aPlannedGameWithARecordedResult_countsSevenDaysAfterTheScoreWasSent() {
        game.setResultRecordedAt(SENT);

        assertThat(UnansweredScores.countsAt(game, result, false)).isEqualTo(SENT.plus(Duration.ofDays(7)));
    }

    @Test
    void aGameLoggedAfterItWasPlayed_neverCountsByItself() {
        game.setOrigin(GameOrigin.LOGGED);

        assertThat(UnansweredScores.countsAt(game, result, false)).isNull();
    }
}
