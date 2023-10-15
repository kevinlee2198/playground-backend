package com.wilton.playground.api.game.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.Set;

public enum TeamDto {
    ;

    public enum Request {
        ;

        public record Save(
                @NotBlank String name,
                String description,
                @JsonProperty("player_ids")
                Set<Long> playerIds
        ) {
        }
    }

    public enum Response {
        ;

        public record Full(
                @NotNull Long id,
                @NotBlank String name,
                String description,
                Set<PlayerDto.Response.Full> players
        ) {
        }
    }
}
