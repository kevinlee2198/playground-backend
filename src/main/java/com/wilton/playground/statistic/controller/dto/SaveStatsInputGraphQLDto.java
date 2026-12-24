package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

public record SaveStatsInputGraphQLDto(
        @NotNull Long gameId,
        @NotNull UUID requestId,
        @NotNull List<@Valid StatsChangeGraphQLDto> stats) {}
