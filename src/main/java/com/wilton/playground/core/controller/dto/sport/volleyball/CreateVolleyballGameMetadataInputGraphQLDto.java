package com.wilton.playground.core.controller.dto.sport.volleyball;

import com.wilton.playground.core.domain.sport.VolleyballFormat;
import jakarta.validation.constraints.NotNull;

public record CreateVolleyballGameMetadataInputGraphQLDto(
        @NotNull VolleyballFormat format,
        Integer bestOf,
        Integer pointsPerSet,
        Integer pointsPerFinalSet,
        Boolean winByTwo) {}
