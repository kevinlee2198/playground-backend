package com.wilton.playground.league.competition.service.dto;

import org.springframework.graphql.data.ArgumentValue;

public record UpdateLeagueTeamRequest(
        Long teamId, ArgumentValue<String> name, ArgumentValue<String> color, ArgumentValue<Long> divisionId) {}
