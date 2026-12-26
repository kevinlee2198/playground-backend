package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import java.util.List;

public record ReportGameResultInputGraphQLDto(
        Long gameId, @Size(min = 2, max = 2) List<@Valid TeamTotalInputGraphQLDto> totals) {}
