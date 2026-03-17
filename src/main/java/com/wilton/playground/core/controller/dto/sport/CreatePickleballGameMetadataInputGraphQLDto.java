package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.PickleballFormat;
import com.wilton.playground.core.domain.PickleballScoringType;
import jakarta.validation.constraints.NotNull;

public record CreatePickleballGameMetadataInputGraphQLDto(
        @NotNull PickleballFormat format,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType) {}
