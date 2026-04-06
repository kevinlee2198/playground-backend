package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum VolleyballStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    KILLS("kills"),
    POINTS("points"),
    ACES("aces"),
    BLOCKS("blocks"),
    ASSISTS("assists"),
    DIGS("digs");

    private final String entityProperty;

    VolleyballStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
