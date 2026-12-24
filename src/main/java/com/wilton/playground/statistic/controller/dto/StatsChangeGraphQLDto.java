package com.wilton.playground.statistic.controller.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;

public record StatsChangeGraphQLDto(
        @NotNull Long userId,
        Map<String, Object> set,
        List<StatIncrementGraphQLDto> increments,
        Map<String, Object> expect) {}
