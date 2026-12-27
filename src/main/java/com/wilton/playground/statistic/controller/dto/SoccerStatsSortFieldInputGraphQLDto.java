package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum SoccerStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    GOALS("goals"),
    ASSISTS("assists"),
    SHOTS("shots"),
    SHOTS_ON_TARGET("shotsOnTarget"),
    SAVES("saves");

    private final String entityProperty;

    SoccerStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
