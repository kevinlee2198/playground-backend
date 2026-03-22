package com.wilton.playground.core.controller.dto.sport.volleyball;

import com.wilton.playground.core.domain.sport.VolleyballFormat;

public record VolleyballGameMetadataInputGraphQLDto(
        VolleyballFormat format, Integer bestOf, Integer pointsPerSet, Integer pointsPerFinalSet, Boolean winByTwo) {}
