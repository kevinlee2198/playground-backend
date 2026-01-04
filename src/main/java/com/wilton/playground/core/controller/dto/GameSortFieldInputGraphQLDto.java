package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum GameSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    START_DATE("start_date"),
    END_DATE("end_date"),
    GAME_STATE("game_state");

    private final String entityProperty;

    GameSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
