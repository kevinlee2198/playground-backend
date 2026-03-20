package com.wilton.playground.core.controller.dto.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisFormat;

public record TennisGameMetadataInputGraphQLDto(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {}
