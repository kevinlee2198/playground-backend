package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import org.springframework.graphql.data.ArgumentValue;

public record UpdateGameInputGraphQLDto(@NotNull Long id, ArgumentValue<Instant> startDate) {}
