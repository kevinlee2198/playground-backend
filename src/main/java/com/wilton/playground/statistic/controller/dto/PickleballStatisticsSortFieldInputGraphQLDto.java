package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum PickleballStatisticsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    POINTS_WON("pointsWon"),
    ACES("aces"),
    WINNERS("winners"),
    UNFORCED_ERRORS("unforcedErrors"),
    DINKS("dinks");

    private final String entityProperty;

    PickleballStatisticsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
