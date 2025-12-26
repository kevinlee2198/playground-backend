package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record SavePlayerInputGraphQLDto(
        @NotNull Long id,
        @NotBlank String firstName,
        @NotBlank String lastName,
        int age,
        float height,
        float weight,
        String biography) {}
