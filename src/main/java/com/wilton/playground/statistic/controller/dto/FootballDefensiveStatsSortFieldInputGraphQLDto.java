package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum FootballDefensiveStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    SOLO_TACKLES("soloTackles"),
    SACKS("sacks"),
    TACKLES_FOR_LOSS("tacklesForLoss"),
    INTERCEPTIONS("interceptions"),
    FORCED_FUMBLES("forcedFumbles"),
    PASSES_DEFENDED("passesDefended");

    private final String entityProperty;

    FootballDefensiveStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
