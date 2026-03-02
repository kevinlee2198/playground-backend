package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateLivestreamInputGraphQLDto(
        @NotNull Long id, ArgumentValue<String> title, ArgumentValue<String> description) {}
