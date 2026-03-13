package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.Set;

public record AddIndividualParticipantsInputGraphQLDto(
        @NotNull Long gameId, @NotEmpty Set<Long> playerIds) {}
