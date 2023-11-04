package com.wilton.playground.game.domain.search;

import com.wilton.playground.common.domain.search.QueryOperator;
import com.wilton.playground.common.domain.search.SearchableField;

import java.util.Set;

/**
 * Fields that can be searched on the Game entity object
 */
public enum SearchableGameField implements SearchableField {
    ID("id"),
    START_DATE("startDate"),
    END_DATE("endDate"),
    SPORT_TYPE("sportType"),
    PLAYER_ID("playerId");

    private final String field;
    private final Set<QueryOperator> operators;

    SearchableGameField(String field) {
        this.field = field;
        this.operators = QueryOperator.asSet();
    }

    SearchableGameField(String field, Set<QueryOperator> operators) {
        this.field = field;
        this.operators = operators;
    }


    @Override
    public String getField() {
        return field;
    }

    @Override
    public Set<QueryOperator> getOperators() {
        return operators;
    }
}
