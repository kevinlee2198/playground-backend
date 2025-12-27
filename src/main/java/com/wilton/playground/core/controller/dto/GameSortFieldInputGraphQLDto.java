package com.wilton.playground.core.controller.dto;

public enum GameSortFieldInputGraphQLDto {
    START_DATE("start_date"),
    END_DATE("end_date"),
    GAME_STATE("game_state");

    private final String entityProperty;

    GameSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    public String getEntityProperty() {
        return entityProperty;
    }
}
