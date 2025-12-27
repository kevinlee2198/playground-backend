package com.wilton.playground.statistic.controller.dto;

public enum BasketballBoxScoreSortFieldInputGraphQLDto {
    POINTS("points"),
    ASSISTS("assists"),
    TOTAL_REBOUNDS("totalRebounds"),
    STEALS("steals"),
    BLOCKS("blocks");

    private final String entityProperty;

    BasketballBoxScoreSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    public String getEntityProperty() {
        return entityProperty;
    }
}
