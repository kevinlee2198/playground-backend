package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.shared.SportType;
import java.util.List;

/**
 * Sport-specific score payload for {@code GameResultService.reportWithScore}. One record per
 * implemented sport, each carrying exactly two {@link TeamScore} entries (one per
 * {@code TeamInstance} on the game). The numeric value's semantics are sport-dependent: raw
 * points for basketball / football / baseball, sets won for tennis / volleyball, games won for
 * pickleball — i.e. whatever {@code GameOutcomeService} reads to determine the winner.
 *
 * <p>SOFTBALL and SWIM are intentionally absent: their {@code *TeamMetadata} entities don't
 * exist yet, so they can't be reported via the score path. Clients can still use the existing
 * two-step flow once those sports gain metadata.
 */
public sealed interface ReportWithScoreInput {

    List<TeamScore> teamScores();

    SportType sport();

    record TeamScore(Long teamInstanceId, int value) {}

    record Basketball(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.BASKETBALL;
        }
    }

    record Football(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.FOOTBALL;
        }
    }

    record Baseball(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.BASEBALL;
        }
    }

    record Tennis(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.TENNIS;
        }
    }

    record Volleyball(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.VOLLEYBALL;
        }
    }

    record Pickleball(List<TeamScore> teamScores) implements ReportWithScoreInput {
        @Override
        public SportType sport() {
            return SportType.PICKLEBALL;
        }
    }
}
