package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotNull;

public record SideTotalInputGraphQLDto(
        @NotNull Long sideId, @NotNull Integer total) {}
