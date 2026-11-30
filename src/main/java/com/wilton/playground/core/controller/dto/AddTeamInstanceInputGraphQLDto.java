package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** At most 100 users, the cap on every list of accounts a roster add takes. */
public record AddTeamInstanceInputGraphQLDto(
        @NotNull Long gameId,
        @NotBlank String name,
        String description,
        @Size(max = 100) Set<Long> userIds) {}
