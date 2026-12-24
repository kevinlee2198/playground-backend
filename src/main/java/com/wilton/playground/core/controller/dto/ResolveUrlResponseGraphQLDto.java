package com.wilton.playground.core.controller.dto;

import com.wilton.playground.core.domain.MediaSource;
import com.wilton.playground.core.domain.MediaType;
import com.wilton.playground.core.service.dto.UrlResolutionResult;

public record ResolveUrlResponseGraphQLDto(
        MediaType type,
        MediaSource source,
        String resolvedUrl,
        String title,
        String description,
        String thumbnailUrl,
        String embedUrl) {

    public static ResolveUrlResponseGraphQLDto from(UrlResolutionResult result) {
        return new ResolveUrlResponseGraphQLDto(
                result.type(),
                result.source(),
                result.resolvedUrl(),
                result.title(),
                result.description(),
                result.thumbnailUrl(),
                result.embedUrl());
    }
}
