package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.shared.SportType;

public record LeagueFilterInputGraphQLDto(String nameContains, SportType sportType, Long organizationId) {}
