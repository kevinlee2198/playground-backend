package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.BasketballFormat;

public record BasketballGameMetadataInputGraphQLDto(BasketballFormat format, Integer periods) {}
