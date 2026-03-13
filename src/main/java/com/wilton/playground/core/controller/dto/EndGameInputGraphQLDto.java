package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record EndGameInputGraphQLDto(
        @NotNull Long id, @NotNull Instant endDate) {}
