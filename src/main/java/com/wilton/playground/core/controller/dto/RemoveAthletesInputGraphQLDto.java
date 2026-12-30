package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.Set;

public record RemoveAthletesInputGraphQLDto(
        Long gameId, @Size(max = 100) Set<Long> athleteIds) {}
