package com.wilton.playground.core.controller.dto.sport.tennis;

import com.wilton.playground.core.domain.sport.TennisFormat;
import jakarta.validation.constraints.NotNull;

public record CreateTennisGameMetadataInputGraphQLDto(
        @NotNull TennisFormat format, Integer bestOf, Boolean tiebreakFinalSet) {}
