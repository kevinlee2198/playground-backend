package com.wilton.playground.api.game.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Map;
import java.util.Set;

public enum TeamInstanceDto {
    ;

    public enum Request {
        ;

        public record Save(
                Long id,
                @NotBlank String name,
                String description,
                @JsonProperty("player_ids")
                Set<Long> playerIds,
                @JsonProperty("team_id")
                Long teamId,
                Map<String, Object> attributes
        ) {
        }
    }

    public enum Response {
        ;

        public record Public(
                @NotNull Long id,
                @NotBlank String name,
                String description,
                Set<PlayerDto.Response.Full> players,
                @JsonProperty("team_id")
                Long teamId,
                Map<String, Object> attributes
        ) {
        }
    }
}

