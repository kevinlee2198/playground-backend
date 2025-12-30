package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;

public record CreatePlayerInputGraphQLDto(
        @NotBlank String firstName, @NotBlank String lastName, int age, Float height, Float weight, String biography) {}
