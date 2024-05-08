package com.wilton.playground.game.search;

import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.common.game.SportType;
import com.wilton.playground.domain.search.QueryOperator;
import com.wilton.playground.domain.search.SearchableField;
import com.wilton.playground.domain.search.TypeConverter;

import java.util.Set;
import java.util.function.Function;

/**
 * Fields that can be searched on the Game entity object
 */
public enum SearchableGameField implements SearchableField {
    ID("id", QueryOperator.getNumericQueryOperators(), TypeConverter::convertToLong),
    START_DATE("startDate", QueryOperator.getNumericQueryOperators(), TypeConverter::convertToInstant),
    END_DATE("endDate", QueryOperator.getNumericQueryOperators(), TypeConverter::convertToInstant),
    SPORT_TYPE("sportType", Set.of(QueryOperator.EQUALS, QueryOperator.NOT_EQUALS, QueryOperator.IN), (Object o) -> TypeConverter.convertToEnum(o, SportType.class)),
    PLAYER_ID("playerId", Set.of(QueryOperator.IN), TypeConverter::convertToLong),
    GAME_STATE("gameState", Set.of(QueryOperator.EQUALS, QueryOperator.NOT_EQUALS, QueryOperator.IN), (Object o) -> TypeConverter.convertToEnum(o, GameStateConstants.GameState.class));

    private final String field;
    private final Set<QueryOperator> operators;
    private final Function<Object, ?> convertingFunction;

    SearchableGameField(String field, Set<QueryOperator> operators, Function<Object, ?> convertingFunction) {
        this.field = field;
        this.operators = operators;
        this.convertingFunction = convertingFunction;
    }

    @Override
    public String getField() {
        return field;
    }

    @Override
    public Set<QueryOperator> getOperators() {
        return operators;
    }

    @Override
    public <R> Function<Object, R> getConvertingFunction() {
        return (Function<Object, R>) convertingFunction;
    }
}
