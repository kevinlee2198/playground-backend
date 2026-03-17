package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;
import com.wilton.playground.core.domain.PickleballScoringType;
import jakarta.validation.constraints.NotNull;

public record CreatePickleballGameMetadataInputGraphQLDto(
        @NotNull SportSubtype subtype,
        Integer bestOf,
        Integer pointsPerGame,
        Boolean winByTwo,
        PickleballScoringType scoringType) {}
