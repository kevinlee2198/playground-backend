package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotNull;

public record TeamTotalInputGraphQLDto(
        @NotNull Long teamInstanceId, @NotNull Integer total) {}
