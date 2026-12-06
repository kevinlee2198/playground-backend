package com.wilton.playground.core.controller.dto;

import java.time.Instant;

public record GameRecordingGraphQLDto(Long gameId, Long recordedById, Instant recordedAt) {}
