package com.wilton.playground.api.game.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.wilton.playground.common.game.GameStateConstants.GameState;
import com.wilton.playground.common.game.SportType;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.Instant;
import java.util.Set;

public enum GameDto {
    ;

    public enum Request {
        ;

        public record Save(
                @NotNull
                @JsonProperty("start_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant startDate,
                @JsonProperty("end_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant endDate,
                @NotNull
                @JsonProperty("sport_type")
                SportType sportType,
                @JsonProperty("team_instances")
                Set<TeamInstanceDto.Request.Save> teamInstances) {
        }
    }

    public enum Response {
        ;

        public record Summary(
                @NotNull
                Long id,
                @NotNull
                @JsonProperty("start_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant startDate,
                @JsonProperty("end_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant endDate,
                @NotNull
                @JsonProperty("sport_type")
                SportType sportType,
                @NotNull
                @JsonProperty("game_state")
                GameState gameState
        ) {
        }

        public record Full(
                @NotNull
                Long id,
                @NotNull
                @JsonProperty("start_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant startDate,
                @JsonProperty("end_date")
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                Instant endDate,
                @NotNull
                @JsonProperty("sport_type")
                SportType sportType,
                @NotNull
                @JsonProperty("game_state")
                GameState gameState,
                @JsonProperty("team_instances")
                Set<TeamInstanceDto.Response.Public> teamInstances) {
        }
    }
}
