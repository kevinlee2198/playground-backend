package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;
import java.util.UUID;

public record AddTeamInstanceInputGraphQLDto(
        @NotNull UUID requestId,
        @NotNull Long gameId,
        @NotBlank String name,
        String description,
        @Size(max = 100) Set<Long> userIds) {}
