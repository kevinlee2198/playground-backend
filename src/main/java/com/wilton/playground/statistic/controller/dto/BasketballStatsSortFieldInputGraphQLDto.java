package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum BasketballStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    POINTS("points"),
    ASSISTS("assists"),
    TOTAL_REBOUNDS("totalRebounds"),
    STEALS("steals"),
    BLOCKS("blocks");

    private final String entityProperty;

    BasketballStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
