package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum FootballOffensiveStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    PASSING_YARDS("passingYards"),
    PASSING_TOUCHDOWNS("passingTouchdowns"),
    RUSHING_YARDS("rushingYards"),
    RUSHING_TOUCHDOWNS("rushingTouchdowns"),
    RECEIVING_YARDS("receivingYards"),
    RECEIVING_TOUCHDOWNS("receivingTouchdowns"),
    RUSH_ATTEMPTS("rushAttempts");

    private final String entityProperty;

    FootballOffensiveStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
