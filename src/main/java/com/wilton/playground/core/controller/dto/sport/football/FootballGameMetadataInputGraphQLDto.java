package com.wilton.playground.core.controller.dto.sport.football;

import com.wilton.playground.core.domain.sport.FootballFormat;

public record FootballGameMetadataInputGraphQLDto(FootballFormat format, Integer periods) {}
