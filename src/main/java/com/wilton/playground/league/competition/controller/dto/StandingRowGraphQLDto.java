package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.service.dto.AheadBy;
import com.wilton.playground.league.competition.service.dto.StandingRow;

public record StandingRowGraphQLDto(
        Long teamId,
        int rank,
        int wins,
        int losses,
        int ties,
        int gamesPlayed,
        Double winPct,
        Integer points,
        int scoreFor,
        int scoreAgainst,
        AheadBy aheadBy) {

    static StandingRowGraphQLDto of(StandingRow row) {
        return new StandingRowGraphQLDto(
                row.teamId(),
                row.rank(),
                row.wins(),
                row.losses(),
                row.ties(),
                row.gamesPlayed(),
                row.winPct(),
                row.points(),
                row.scoreFor(),
                row.scoreAgainst(),
                row.aheadBy());
    }
}
