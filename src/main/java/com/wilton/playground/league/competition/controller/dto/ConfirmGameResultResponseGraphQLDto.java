package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.core.controller.dto.GameGraphQLDto;

public record ConfirmGameResultResponseGraphQLDto(GameResultGraphQLDto result, GameGraphQLDto game) {}
