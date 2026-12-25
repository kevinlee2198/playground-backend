package com.wilton.playground.core.controller.dto.sport.volleyball;

import com.wilton.playground.core.domain.sport.VolleyballFormat;
import org.springframework.graphql.data.ArgumentValue;

public record VolleyballGameMetadataInputGraphQLDto(
        VolleyballFormat format,
        ArgumentValue<Integer> bestOf,
        ArgumentValue<Integer> pointsPerSet,
        ArgumentValue<Integer> pointsPerFinalSet,
        ArgumentValue<Boolean> winByTwo) {}
