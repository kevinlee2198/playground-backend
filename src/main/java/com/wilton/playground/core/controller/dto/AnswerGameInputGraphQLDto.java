package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.GameAnswer;

public record AnswerGameInputGraphQLDto(Long gameId, GameAnswer answer, Long sideId, String token) {}
