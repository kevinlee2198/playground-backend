package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum PickleballStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    POINTS_WON("pointsWon"),
    ACES("aces"),
    WINNERS("winners"),
    UNFORCED_ERRORS("unforcedErrors"),
    DINKS("dinks");

    private final String entityProperty;

    PickleballStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
