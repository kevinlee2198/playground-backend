package com.wilton.playground.league.competition.controller.dto;

public record UpdateLeagueTeamInputGraphQLDto(Long teamId, String name, String color, Long expectedVersion) {}
