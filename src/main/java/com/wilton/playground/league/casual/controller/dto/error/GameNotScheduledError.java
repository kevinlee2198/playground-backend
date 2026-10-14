package com.wilton.playground.league.casual.controller.dto.error;

import com.wilton.playground.common.shared.GameStatus;

public record GameNotScheduledError(String message, Long gameId, GameStatus status) {}
