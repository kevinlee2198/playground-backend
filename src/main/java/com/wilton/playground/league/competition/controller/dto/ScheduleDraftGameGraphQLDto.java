package com.wilton.playground.league.competition.controller.dto;

import java.time.LocalDateTime;

public record ScheduleDraftGameGraphQLDto(
        LeagueTeamGraphQLDto homeTeam, LeagueTeamGraphQLDto awayTeam, LocalDateTime localStart, String court) {}
