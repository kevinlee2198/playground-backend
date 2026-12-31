package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.domain.Division;

public record DivisionGraphQLDto(Long id, String name) {

    public static DivisionGraphQLDto of(Division division) {
        return new DivisionGraphQLDto(division.getId(), division.getName());
    }
}
