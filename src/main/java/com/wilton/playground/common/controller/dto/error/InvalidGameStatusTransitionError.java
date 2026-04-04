package com.wilton.playground.common.controller.dto.error;

import com.wilton.playground.common.shared.GameStatus;

public record InvalidGameStatusTransitionError(String message, GameStatus currentStatus) {}
