package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.GameStateConstants.GameState;
import com.wilton.playground.common.core.SportType;
import java.time.Instant;

public record GameFilterInputGraphQLDto(
        Long playerId,
        Instant startAfter,
        Instant startBefore,
        Instant endAfter,
        Instant endBefore,
        SportType sportType,
        GameState gameState) {}
