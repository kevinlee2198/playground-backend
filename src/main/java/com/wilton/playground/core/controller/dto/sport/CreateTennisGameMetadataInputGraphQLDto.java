package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.TennisFormat;
import jakarta.validation.constraints.NotNull;

public record CreateTennisGameMetadataInputGraphQLDto(
        @NotNull TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {}
