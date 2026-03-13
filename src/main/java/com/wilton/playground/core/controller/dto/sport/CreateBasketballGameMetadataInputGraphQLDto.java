package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.common.core.SportType.SportSubtype;
import jakarta.validation.constraints.NotNull;

public record CreateBasketballGameMetadataInputGraphQLDto(
        @NotNull SportSubtype subtype, Integer periods) {}
