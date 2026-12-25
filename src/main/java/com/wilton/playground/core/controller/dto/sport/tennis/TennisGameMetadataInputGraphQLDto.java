package com.wilton.playground.core.controller.dto.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisFormat;
import org.springframework.graphql.data.ArgumentValue;

public record TennisGameMetadataInputGraphQLDto(
        TennisFormat format, ArgumentValue<Integer> bestOf, ArgumentValue<Boolean> tiebreakFinalSet) {}
