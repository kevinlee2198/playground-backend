package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.league.competition.domain.SeasonStatus;

public record SetSeasonStatusInputGraphQLDto(Long seasonId, SeasonStatus status) {}
