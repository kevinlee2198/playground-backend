package com.wilton.playground.core.controller.dto.sport.soccer;

import com.wilton.playground.core.domain.sport.SoccerFormat;

public record SoccerGameMetadataGraphQLDto(SoccerFormat format, Integer periods, Integer minutesPerPeriod) {}
