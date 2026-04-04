package com.wilton.playground.core.controller.dto.error;

import java.util.List;

public record PlayerNotFoundError(String message, Long playerId, List<Long> playerIds) {}
