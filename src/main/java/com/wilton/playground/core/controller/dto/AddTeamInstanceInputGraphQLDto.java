package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.Set;

public record AddTeamInstanceInputGraphQLDto(
        @NotNull Long gameId, @NotBlank String name, String description, Set<Long> playerIds) {}
