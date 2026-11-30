package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** At most 100 users: each is its own authorization check. */
public record AddIndividualParticipantsInputGraphQLDto(
        @NotNull Long gameId, @NotEmpty @Size(max = 100) Set<Long> userIds) {}
