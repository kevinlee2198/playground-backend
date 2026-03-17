package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.TennisFormat;

public record TennisGameMetadataInputGraphQLDto(TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {}
