package com.wilton.playground.league.competition.controller.dto;

import java.util.UUID;

public record CreateLeagueTeamInputGraphQLDto(
        UUID requestId, Long seasonId, String name, String color, Long divisionId) {}
