package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.common.shared.SportType;
import java.util.List;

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
