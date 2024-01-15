package com.wilton.playground.api.graphql.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record SavePlayerResponse(
        @NotNull
        Long id,
        @NotBlank
        String firstName,
        @NotBlank
        String lastName,
        int age,
        Float height,
        Float weight
) {
}
