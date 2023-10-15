package com.wilton.playground.game.service.dto;

import java.util.Set;

public record TeamSaveRequest(
        Long id,
        String name,
        String description,
        Set<Long> playerIds

) {
}
