package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.GameAthlete;

public record GameAthleteGraphQLDto(Long id, String typedName, Long accountId) {

    public static GameAthleteGraphQLDto of(GameAthlete athlete) {
        return new GameAthleteGraphQLDto(
                athlete.getId(),
                athlete.getPerson().getName(),
                athlete.getPerson().getUserId());
    }
}
