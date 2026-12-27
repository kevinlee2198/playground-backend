package com.wilton.playground.league.competition.controller.dto;

import java.time.LocalDateTime;

public record RescheduleGameInputGraphQLDto(Long gameId, LocalDateTime newLocalStart) {}
