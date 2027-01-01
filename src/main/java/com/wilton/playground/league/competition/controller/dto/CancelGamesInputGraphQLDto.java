package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.List;

public record CancelGamesInputGraphQLDto(
        List<Long> gameIds, @Size(max = 1000) String reason) {}
