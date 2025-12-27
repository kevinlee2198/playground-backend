package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

public record SaveBasketballBoxScoreInputGraphQLDto(
        @NotEmpty List<SaveBasketballBoxScoreRequestGraphQLDto> basketballBoxScores) {}
