package com.wilton.playground.core.controller.dto;

import java.util.UUID;

public record AddAthleteInputGraphQLDto(UUID requestId, Long gameId, Long sideId, NewAthlete athlete) {

    public record NewAthlete(Long userId, String guestName, Long guestId) {}
}
