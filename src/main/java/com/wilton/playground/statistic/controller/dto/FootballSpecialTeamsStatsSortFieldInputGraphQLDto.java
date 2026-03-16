package com.wilton.playground.statistic.controller.dto;

import com.wilton.playground.common.api.SortFieldGraphQLDto;

public enum FootballSpecialTeamsStatsSortFieldInputGraphQLDto implements SortFieldGraphQLDto {
    FIELD_GOALS_MADE("fieldGoalsMade"),
    PUNT_YARDS("puntYards"),
    PUNT_RETURN_YARDS("puntReturnYards"),
    KICK_RETURN_YARDS("kickReturnYards"),
    KICK_RETURN_TOUCHDOWNS("kickReturnTouchdowns"),
    LONGEST_FIELD_GOAL("longestFieldGoal");

    private final String entityProperty;

    FootballSpecialTeamsStatsSortFieldInputGraphQLDto(String entityProperty) {
        this.entityProperty = entityProperty;
    }

    @Override
    public String getEntityProperty() {
        return entityProperty;
    }
}
