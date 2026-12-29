package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record CreateOrganizationInputGraphQLDto(@NotNull UUID requestId, String name, String description) {}
