package com.wilton.playground.league.competition.service.dto;

public record UpdateLeagueTeamRequest(Long teamId, String name, String color, Long expectedVersion) {}
