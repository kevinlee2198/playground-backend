package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum VolleyballStatisticsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    KILLS("kills"),
    POINTS("points"),
    ACES("aces"),
    BLOCKS("blocks"),
    ASSISTS("assists"),
    DIGS("digs");

    private final String entityProperty;

    VolleyballStatisticsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
