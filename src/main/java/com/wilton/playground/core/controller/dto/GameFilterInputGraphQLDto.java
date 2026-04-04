package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.common.shared.SportType;
import jakarta.validation.Valid;
import java.time.Instant;

public record GameFilterInputGraphQLDto(
        Long playerId,
        Instant startAfter,
        Instant startBefore,
        SportType sportType,
        GameStatus gameStatus,
        Boolean organizedByMe,
        Boolean invitedToMe,
        Boolean myGames,
        @Valid NearLocationInputGraphQLDto nearLocation) {

    public static GameFilterInputGraphQLDto empty() {
        return new GameFilterInputGraphQLDto(null, null, null, null, null, null, null, null, null);
    }
}
