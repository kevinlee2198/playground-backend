package com.wilton.playground.core.controller.dto.sport;

import com.wilton.playground.core.domain.FootballFormat;
import jakarta.validation.constraints.NotNull;

public record CreateFootballGameMetadataInputGraphQLDto(
        @NotNull FootballFormat format, Integer periods) {}
