package com.wilton.playground.api.game.statistic.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wilton.playground.api.game.controller.dto.PlayerDto;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public enum BasketballBoxScoreDto {
    ;

    public enum Request {
        ;

        public record Save(
                @NotNull
                @JsonProperty("player_id")
                Long playerId,
                @NotNull
                @JsonProperty("game_id")
                Long gameId,
                @JsonProperty("defensive_rebounds")
                Integer defensiveRebounds,
                @JsonProperty("offensive_rebounds")
                Integer offensiveRebounds,
                Integer assists,
                Integer steals,
                Integer blocks,
                Integer turnovers,
                @JsonProperty("personal_fouls")
                Integer personalFouls,
                @JsonProperty("three_pointers_made")
                Integer threePointersMade,
                @JsonProperty("three_pointers_attempted")
                Integer threePointersAttempted,
                @JsonProperty("two_pointers_made")
                Integer twoPointersMade,
                @JsonProperty("two_pointers_attempted")
                Integer twoPointersAttempted,
                @JsonProperty("free_throws_made")
                Integer freeThrowsMade,
                @JsonProperty("free_throws_attempted")
                Integer freeThrowsAttempted
        ) {
        }
    }

    public enum Response {
        ;

        public record Full(
                @NotNull
                PlayerDto.Response.Full player,
                @NotNull
                Long gameId,
                @JsonProperty("defensive_rebounds")
                Integer defensiveRebounds,
                @JsonProperty("offensive_rebounds")
                Integer offensiveRebounds,
                @JsonProperty("total_rebounds")
                Integer totalRebounds,
                Integer assists,
                Integer steals,
                Integer blocks,
                Integer turnovers,
                @JsonProperty("personal_fouls")
                Integer personalFouls,
                Integer points,
                @JsonProperty("field_goals_made")
                Integer fieldGoalsMade,
                @JsonProperty("field_goals_attempted")
                Integer fieldGoalsAttempted,
                @JsonProperty("field_goal_percentage")
                Float fieldGoalPercentage,
                @JsonProperty("three_pointers_made")
                Integer threePointersMade,
                @JsonProperty("three_pointers_attempted")
                Integer threePointersAttempted,
                @JsonProperty("three_pointer_percentage")
                Float threePointerPercentage,
                @JsonProperty("two_pointers_made")
                Integer twoPointersMade,
                @JsonProperty("two_pointers_attempted")
                Integer twoPointersAttempted,
                @JsonProperty("two_pointer_percentage")
                Float twoPointerPercentage,
                @JsonProperty("free_throws_made")
                Integer freeThrowsMade,
                @JsonProperty("free_throws_attempted")
                Integer freeThrowsAttempted,
                @JsonProperty("free_throw_percentage")
                Float freeThrowPercentage
        ) {
        }

        public record TeamScore(
                @JsonProperty("team_instance_id")
                Long teamInstanceId,
                Integer points
        ) {
        }
        public record GameScore(
                @JsonProperty("game_id")
                Long gameId,
                @JsonProperty("team_scores")
                Set<TeamScore> teamScores
        ) {
        }
    }
}
