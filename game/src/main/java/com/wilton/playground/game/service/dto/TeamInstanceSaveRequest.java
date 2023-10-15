package com.wilton.playground.game.service.dto;

import java.util.Map;
import java.util.Set;

public record TeamInstanceSaveRequest(
        Long id,
        String name,
        String description,
        Set<Long> playerIds,
        Long teamId,
        Map<String, Object> attributes
) {
}
