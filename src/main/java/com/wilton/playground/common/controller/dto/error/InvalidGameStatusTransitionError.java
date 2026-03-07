package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.core.GameStatus;

public record InvalidGameStatusTransitionError(String message, GameStatus currentStatus) {}
