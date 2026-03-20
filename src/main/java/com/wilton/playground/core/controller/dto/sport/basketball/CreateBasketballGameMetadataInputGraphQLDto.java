package com.wilton.playground.core.controller.dto.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballFormat;
import jakarta.validation.constraints.NotNull;

public record CreateBasketballGameMetadataInputGraphQLDto(
        @NotNull BasketballFormat format, Integer periods) {}
