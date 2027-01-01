package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;

public record GameFilterInputGraphQLDto(
        Long userId,
        Instant startAfter,
        Instant startBefore,
        Instant activeAfter,
        SportType sportType,
        List<GameStatus> gameStatuses,
        Boolean organizedByMe,
        Boolean notAnsweredByMe,
        Boolean myGames,
        Boolean expectsMe,
        Boolean resultWaitsForMe,
        @Valid NearLocationInputGraphQLDto nearLocation,
        Long venueId) {

    public static GameFilterInputGraphQLDto empty() {
        return new GameFilterInputGraphQLDto(
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }
}
