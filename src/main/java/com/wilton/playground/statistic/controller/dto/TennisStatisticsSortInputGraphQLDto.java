package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortInputGraphQLDto;
import org.springframework.data.domain.Sort;

public record TennisStatisticsSortInputGraphQLDto(
        TennisStatisticsSortFieldInputGraphQLDto field, Sort.Direction direction) implements SortInputGraphQLDto {}
