package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum BasketballBoxScoreSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    POINTS("points"),
    ASSISTS("assists"),
    TOTAL_REBOUNDS("totalRebounds"),
    STEALS("steals"),
    BLOCKS("blocks");

    private final String entityProperty;

    BasketballBoxScoreSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
