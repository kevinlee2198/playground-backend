package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.common.game.GameStateConstants.GameState;
import com.wilton.playground.common.game.SportType;

import java.time.Instant;
import java.util.List;

public record SaveGameResponse(
        Long id,
        Instant startDate,
        SportType sportType,
        GameState gameState,
        List<SaveTeamInstanceResponse> teamInstances
) {
}
