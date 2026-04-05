package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.LivestreamSource;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

public record StartLivestreamInputGraphQLDto(
        @NotNull Long gameId,
        @NotNull LivestreamSource source,
        @NotEmpty String title,
        String description,
        @NotEmpty String url,
        @NotEmpty String embedUrl) {}
