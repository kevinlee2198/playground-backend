package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

public record RescheduleGameInputGraphQLDto(Long gameId, Instant newStartDate) {}
