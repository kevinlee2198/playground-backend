package com.wilton.playground.core.service.dto;

import com.wilton.playground.core.domain.GameAnswer;

public record GivenAnswer(Long athleteId, Long gameId, Long sideId, Long userId, GameAnswer answer) {}
