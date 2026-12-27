package com.wilton.playground.core.service.dto.sport;

import com.wilton.playground.core.domain.sport.PickleballScoringType;
import org.springframework.graphql.data.ArgumentValue;

public sealed interface GameMetadataUpdate {

    record Baseball(ArgumentValue<Integer> innings) implements GameMetadataUpdate {}

    record Basketball(ArgumentValue<Integer> periods) implements GameMetadataUpdate {}

    record Tennis(ArgumentValue<Integer> bestOf, ArgumentValue<Boolean> tiebreakFinalSet)
            implements GameMetadataUpdate {}

    record Football(ArgumentValue<Integer> periods) implements GameMetadataUpdate {}

    record Pickleball(
            ArgumentValue<Integer> bestOf,
            ArgumentValue<Integer> pointsPerGame,
            ArgumentValue<Boolean> winByTwo,
            ArgumentValue<PickleballScoringType> scoringType)
            implements GameMetadataUpdate {}

    record Volleyball(
            ArgumentValue<Integer> bestOf,
            ArgumentValue<Integer> pointsPerSet,
            ArgumentValue<Integer> pointsPerFinalSet,
            ArgumentValue<Boolean> winByTwo)
            implements GameMetadataUpdate {}

    record Soccer(ArgumentValue<Integer> periods, ArgumentValue<Integer> minutesPerPeriod)
            implements GameMetadataUpdate {}
}
