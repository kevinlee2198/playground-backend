package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.GameStatus;

public record GameNotReportableError(String message, Long gameId, GameStatus gameStatus) {}
