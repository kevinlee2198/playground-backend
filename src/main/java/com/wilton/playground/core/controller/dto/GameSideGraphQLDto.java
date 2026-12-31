package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.domain.GameSide;

public record GameSideGraphQLDto(
        Long id, Long gameId, String name, String description, SportType sportType, Long leagueTeamId) {

    public static GameSideGraphQLDto of(GameSide side) {
        return of(side, side.getGame().getSportType());
    }

    public static GameSideGraphQLDto of(GameSide side, SportType sportType) {
        return new GameSideGraphQLDto(
                side.getId(),
                side.getGame().getId(),
                side.getName(),
                side.getDescription(),
                sportType,
                side.getLeagueTeamId());
    }
}
