package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.Size;

public record DisputeGameResultInputGraphQLDto(
        Long gameId, @Size(max = 1000) String note) {}
