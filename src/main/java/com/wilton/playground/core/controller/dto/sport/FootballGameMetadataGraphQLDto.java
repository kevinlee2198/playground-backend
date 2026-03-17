package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.FootballFormat;

public record FootballGameMetadataGraphQLDto(FootballFormat format, Integer periods) {}
