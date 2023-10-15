package com.wilton.playground.api.game.controller.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public enum PlayerDto {
    ;

    public enum Request {
        ;

        public record Save(
                @NotBlank @JsonProperty("first_name") String firstName,
                @NotBlank @JsonProperty("last_name") String lastName,
                int age, Float height, Float weight
        ) {
        }
    }

    public enum Response {
        ;

        public record Full(
                @NotNull Long id,
                @NotBlank @JsonProperty("first_name") String firstName,
                @NotBlank @JsonProperty("last_name") String lastName,
                int age, Float height, Float weight
        ) {
        }
    }
}

