package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.TennisFormat;

public record TennisGameMetadataGraphQLDto(TennisFormat format, int bestOf, boolean tiebreakFinalSet) {}
