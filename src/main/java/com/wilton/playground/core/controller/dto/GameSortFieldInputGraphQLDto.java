package com.wilton.playground.core.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum GameSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    START_DATE("startDate"),
    GAME_STATE("gameState");

    private final String entityProperty;

    GameSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
