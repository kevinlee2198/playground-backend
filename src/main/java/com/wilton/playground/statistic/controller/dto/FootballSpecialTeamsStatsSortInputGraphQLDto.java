package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortInputGraphQLDto;
import org.springframework.data.domain.Sort;

public record FootballSpecialTeamsStatsSortInputGraphQLDto(
        FootballSpecialTeamsStatsSortFieldInputGraphQLDto field, Sort.Direction direction)
        implements SortInputGraphQLDto {}
