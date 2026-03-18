package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum BaseballBattingStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    HITS("hits"),
    HOME_RUNS("homeRuns"),
    RBI("rbi"),
    BATTING_AVERAGE("battingAverage"),
    RUNS("runs");

    private final String entityProperty;

    BaseballBattingStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
