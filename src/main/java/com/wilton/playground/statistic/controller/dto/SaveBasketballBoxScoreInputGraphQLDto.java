package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.Size;
import java.util.List;

public record SaveBasketballBoxScoreInputGraphQLDto(
        @Size(min = 1, max = 50) List<SaveBasketballBoxScoreRequestGraphQLDto> basketballBoxScores) {}
