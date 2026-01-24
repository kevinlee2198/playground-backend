package com.wilton.playground.core.controller.dto;

import jakarta.validation.constraints.NotNull;

public record RemoveIndividualParticipantInputGraphQLDto(@NotNull Long gameId, @NotNull Long playerId) {}
