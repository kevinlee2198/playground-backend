package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.league.exception.ScoreErrorCode;

public record TeamScoreError(String message, ScoreErrorCode code, Long gameId, Long teamInstanceId) {}
