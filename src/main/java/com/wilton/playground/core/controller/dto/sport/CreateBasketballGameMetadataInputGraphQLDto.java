package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.BasketballFormat;
import jakarta.validation.constraints.NotNull;

public record CreateBasketballGameMetadataInputGraphQLDto(
        @NotNull BasketballFormat format, Integer periods) {}
