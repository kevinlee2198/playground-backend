package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record UpdatePlayerInputGraphQLDto(
        @NotNull Long id,
        ArgumentValue<String> firstName,
        ArgumentValue<String> lastName,
        ArgumentValue<Integer> age,
        ArgumentValue<Float> height,
        ArgumentValue<Float> weight,
        ArgumentValue<String> biography) {}
