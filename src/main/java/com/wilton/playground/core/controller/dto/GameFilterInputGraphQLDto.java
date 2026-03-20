package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.core.SportType;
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
        NearLocationInputGraphQLDto nearLocation) {}
