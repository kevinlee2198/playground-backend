package com.wilton.playground.league.competition.controller.dto;

import org.springframework.graphql.data.ArgumentValue;

public record UpdateLeagueTeamInputGraphQLDto(
        Long teamId, ArgumentValue<String> name, ArgumentValue<String> color, ArgumentValue<Long> divisionId) {}
