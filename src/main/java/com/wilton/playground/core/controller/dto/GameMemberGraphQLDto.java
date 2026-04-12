package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.shared.GameRole;

public record GameMemberGraphQLDto(Long id, Long userId, GameRole role) implements HasUserGraphQLDto {
    @Override
    public Long getUserId() {
        return userId;
    }
}
