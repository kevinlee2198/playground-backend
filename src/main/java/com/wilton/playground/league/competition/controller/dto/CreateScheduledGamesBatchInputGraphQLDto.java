package com.wilton.playground.league.competition.controller.dto;

import java.util.List;

public record CreateScheduledGamesBatchInputGraphQLDto(List<CreateScheduledGameInputGraphQLDto> games) {}
