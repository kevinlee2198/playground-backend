package com.wilton.playground.core.service.dto;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record CreateSideRequest(
        UUID requestId,
        Long gameId,
        String name,
        String description,
        Set<Long> userIds,
        Long leagueTeamId,
        String color) {

    public CreateSideRequest {
        userIds = Objects.requireNonNullElse(userIds, Set.of());
    }
}
