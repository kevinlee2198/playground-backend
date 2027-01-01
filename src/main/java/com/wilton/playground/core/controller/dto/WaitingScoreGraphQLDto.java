package com.wilton.playground.core.controller.dto;

import java.time.Instant;

public record WaitingScoreGraphQLDto(GameSideGraphQLDto sentBy, Instant countsAt, boolean isDisputed) {}
