package com.wilton.playground.core.service.dto;

import com.wilton.playground.common.core.MediaSource;
import com.wilton.playground.common.core.MediaType;

public record UrlResolutionResult(
        MediaType type,
        MediaSource source,
        String resolvedUrl,
        String title,
        String description,
        String thumbnailUrl,
        String embedUrl,
        Integer embedWidth,
        Integer embedHeight) {}
