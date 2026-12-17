package com.wilton.playground.league.competition.controller.dto;

import java.time.Instant;

public record GameResultGraphQLDto(
        Long id,
        Long reportedById,
        Instant reportedAt,
        Long confirmedById,
        Instant confirmedAt,
        Long forfeitWinnerTeamInstanceId) {}
