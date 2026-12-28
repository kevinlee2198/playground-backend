package com.wilton.playground.league.competition.controller.dto;

import jakarta.validation.Valid;
import java.util.List;

public record CreateScheduledGamesBatchInputGraphQLDto(List<@Valid CreateScheduledGameInputGraphQLDto> games) {}
