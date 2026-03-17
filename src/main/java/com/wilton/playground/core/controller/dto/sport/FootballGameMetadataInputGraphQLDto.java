package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.FootballFormat;

public record FootballGameMetadataInputGraphQLDto(FootballFormat format, Integer periods) {}
