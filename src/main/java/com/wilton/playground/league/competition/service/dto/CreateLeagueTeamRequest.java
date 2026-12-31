package com.wilton.playground.league.competition.service.dto;

import java.util.UUID;

public record CreateLeagueTeamRequest(UUID requestId, Long seasonId, String name, String color, Long divisionId) {}
