package com.wilton.playground.statistic.controller.dto;

import org.springframework.data.domain.Sort;

public record BasketballBoxScoreSortInputGraphQLDto(
        BasketballBoxScoreSortFieldInputGraphQLDto field, Sort.Direction direction) {}
