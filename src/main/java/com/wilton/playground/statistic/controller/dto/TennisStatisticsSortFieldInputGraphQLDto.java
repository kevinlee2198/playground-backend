package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum TennisStatisticsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    ACES("aces"),
    TOTAL_POINTS_WON("totalPointsWon"),
    WINNERS("winners"),
    UNFORCED_ERRORS("unforcedErrors"),
    DOUBLE_FAULTS("doubleFaults");

    private final String entityProperty;

    TennisStatisticsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
