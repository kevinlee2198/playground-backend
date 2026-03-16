package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.HasUserGraphQLDto;
import com.wilton.playground.common.core.LivestreamProvider;
import com.wilton.playground.common.core.LivestreamStatus;
import java.net.URI;

public record LivestreamGraphQLDto(
        Long id,
        Long gameId,
        String userId,
        LivestreamProvider provider,
        String title,
        String description,
        URI streamUrl,
        LivestreamStatus status)
        implements HasUserGraphQLDto {
    @Override
    public String getUserId() {
        return userId;
    }
}
