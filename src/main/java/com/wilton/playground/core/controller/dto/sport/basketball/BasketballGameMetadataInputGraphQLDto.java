package com.wilton.playground.core.controller.dto.sport.basketball;

import com.wilton.playground.core.domain.sport.BasketballFormat;

public record BasketballGameMetadataInputGraphQLDto(BasketballFormat format, Integer periods) {}
