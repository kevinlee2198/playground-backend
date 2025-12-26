package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.SportType;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public record SaveGameInputGraphQLDto(Long id, @NotNull Instant startDate, @NotNull SportType sportType) {}
