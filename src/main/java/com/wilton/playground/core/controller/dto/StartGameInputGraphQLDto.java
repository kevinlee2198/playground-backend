package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record StartGameInputGraphQLDto(@NotNull Long id, Instant startDate) {}
