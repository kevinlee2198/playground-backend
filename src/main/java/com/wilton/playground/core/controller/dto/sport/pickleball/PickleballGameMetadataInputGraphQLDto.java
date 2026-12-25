package com.wilton.playground.core.controller.dto.sport.pickleball;

import com.wilton.playground.core.domain.sport.PickleballFormat;
import com.wilton.playground.core.domain.sport.PickleballScoringType;
import org.springframework.graphql.data.ArgumentValue;

public record PickleballGameMetadataInputGraphQLDto(
        PickleballFormat format,
        ArgumentValue<Integer> bestOf,
        ArgumentValue<Integer> pointsPerGame,
        ArgumentValue<Boolean> winByTwo,
        ArgumentValue<PickleballScoringType> scoringType) {}
