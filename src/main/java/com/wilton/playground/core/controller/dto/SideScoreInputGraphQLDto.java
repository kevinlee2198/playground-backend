package com.wilton.playground.core.controller.dto;

import jakarta.validation.Valid;
import java.util.List;

public record SideScoreInputGraphQLDto(
        Integer points, List<@Valid SetPointsInputGraphQLDto> sets, List<@Valid TennisSetInputGraphQLDto> tennisSets) {}
