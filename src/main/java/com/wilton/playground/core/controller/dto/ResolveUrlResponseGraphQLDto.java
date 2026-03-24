package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;
import com.wilton.playground.core.service.dto.UrlResolutionResult;

public record ResolveUrlResponseGraphQLDto(
        MediaType type,
        MediaSource source,
        String resolvedUrl,
        String title,
        String description,
        String thumbnailUrl,
        String embedUrl,
        Integer embedWidth,
        Integer embedHeight) {

    public static ResolveUrlResponseGraphQLDto from(UrlResolutionResult result) {
        return new ResolveUrlResponseGraphQLDto(
                result.type(),
                result.source(),
                result.resolvedUrl(),
                result.title(),
                result.description(),
                result.thumbnailUrl(),
                result.embedUrl(),
                result.embedWidth(),
                result.embedHeight());
    }
}
