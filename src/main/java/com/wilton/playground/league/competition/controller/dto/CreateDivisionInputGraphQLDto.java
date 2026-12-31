package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateDivisionInputGraphQLDto(@NotNull UUID requestId, Long seasonId, String name) {}
