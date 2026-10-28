package com.wilton.playground.league.competition.domain;

import static org.assertj.core.api.Assertions.assertThat;

import com.wilton.playground.common.shared.GameStatus;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class GameOutcomesTest {

    private static GameResult unconfirmed() {
        GameResult row = new GameResult();
        row.setId(1L);
        row.setReportedAt(Instant.parse("2026-01-01T12:00:00Z"));
        return row;
    }

    private static GameResult confirmed() {
        GameResult row = unconfirmed();
        row.setConfirmedAt(Instant.parse("2026-01-01T13:00:00Z"));
        return row;
    }

    private static List<GameResult> rows() {
        return Arrays.asList(null, unconfirmed(), confirmed());
    }

    @Nested
    class Derive {

        @ParameterizedTest
        @EnumSource(GameStatus.class)
        void isTotal(GameStatus status) {
            for (GameResult row : rows()) {
                for (boolean winnerDerivable : new boolean[] {true, false}) {
                    assertThat(GameOutcomes.derive(status, row, winnerDerivable))
                            .isNotNull();
                }
            }
        }

        @Test
        void confirmedRow_isConfirmed() {
            assertThat(GameOutcomes.derive(GameStatus.FINALIZED, confirmed(), false))
                    .isEqualTo(GameOutcome.CONFIRMED);
        }

        @Test
        void unconfirmedRow_isReportedAwaitingConfirm() {
            assertThat(GameOutcomes.derive(GameStatus.COMPLETE, unconfirmed(), true))
                    .isEqualTo(GameOutcome.REPORTED_AWAITING_CONFIRM);
        }

        @Test
        void noRow_isScoreEnteredWhenWinnerDerivable() {
            assertThat(GameOutcomes.derive(GameStatus.COMPLETE, null, true)).isEqualTo(GameOutcome.SCORE_ENTERED);
        }

        @Test
        void noRow_isNotReportedWhenWinnerNotDerivable() {
            assertThat(GameOutcomes.derive(GameStatus.COMPLETE, null, false)).isEqualTo(GameOutcome.NOT_REPORTED);
        }

        @Test
        void forfeitedStatus_winsOverRow() {
            for (GameResult row : rows()) {
                assertThat(GameOutcomes.derive(GameStatus.FORFEITED, row, true)).isEqualTo(GameOutcome.FORFEITED);
            }
        }

        @Test
        void cancelledStatus_winsOverRow() {
            for (GameResult row : rows()) {
                assertThat(GameOutcomes.derive(GameStatus.CANCELLED, row, true)).isEqualTo(GameOutcome.CANCELLED);
            }
        }
    }
}
