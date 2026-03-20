package com.wilton.playground.core.controller.dto.sport.pickleball;

import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;

public record PickleballGameMetadataInputGraphQLDto(
        PickleballFormat format,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType) {}
