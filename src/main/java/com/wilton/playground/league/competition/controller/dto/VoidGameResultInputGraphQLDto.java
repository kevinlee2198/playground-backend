package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record VoidGameResultInputGraphQLDto(
        Long gameId, @NotBlank @Size(max = 1000) String reason) {}
