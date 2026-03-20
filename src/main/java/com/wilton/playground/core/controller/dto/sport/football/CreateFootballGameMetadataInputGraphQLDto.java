package com.wilton.playground.core.controller.dto.sport.football;

import com.wilton.playground.core.domain.sport.FootballFormat;
import jakarta.validation.constraints.NotNull;

public record CreateFootballGameMetadataInputGraphQLDto(
        @NotNull FootballFormat format, Integer periods) {}
