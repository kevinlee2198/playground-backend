package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;
import jakarta.validation.constraints.NotNull;

public record CreateTennisGameMetadataInputGraphQLDto(
        @NotNull SportSubtype subtype, Integer bestOf, Boolean tiebreakFinalSet) {}
