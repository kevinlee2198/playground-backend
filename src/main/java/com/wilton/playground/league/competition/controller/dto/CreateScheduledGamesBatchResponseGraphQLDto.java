package com.wilton.playground.league.competition.controller.dto;

import java.util.List;

public record CreateScheduledGamesBatchResponseGraphQLDto(List<CreateScheduledGameRowOutcomeGraphQLDto> results) {}
