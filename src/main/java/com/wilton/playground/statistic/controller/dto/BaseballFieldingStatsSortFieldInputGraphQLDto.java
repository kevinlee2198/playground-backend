package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum BaseballFieldingStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    PUTOUTS("putouts"),
    ASSISTS("assists"),
    ERRORS("errors"),
    FIELDING_PERCENTAGE("fieldingPercentage");

    private final String entityProperty;

    BaseballFieldingStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
