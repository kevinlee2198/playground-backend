package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum BaseballPitchingStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    INNINGS_PITCHED("inningsPitchedThirds"),
    STRIKEOUTS("strikeouts"),
    ERA("era"),
    WALKS("walks");

    private final String entityProperty;

    BaseballPitchingStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
