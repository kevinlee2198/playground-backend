package com.wilton.playground.league.casual.controller.dto;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;

public record CreateGameFromSeriesOccurrenceResponseGraphQLDto(GameGraphQLDto game, boolean created) {}
