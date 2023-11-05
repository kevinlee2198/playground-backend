package com.wilton.playground.game.domain.search;

import com.wilton.playground.common.domain.search.QueryOperator;
import com.wilton.playground.common.domain.search.SearchableField;
import com.wilton.playground.common.domain.search.TypeConverter;
import com.wilton.playground.common.game.SportType;

import java.util.Set;
import java.util.function.Function;

/**
 * Fields that can be searched on the Game entity object
 */
public enum SearchableGameField implements SearchableField {
    ID("id", TypeConverter::convertToLong),
    START_DATE("startDate", TypeConverter::convertToInstant),
    END_DATE("endDate", TypeConverter::convertToInstant),
    SPORT_TYPE("sportType", (Object o) -> TypeConverter.convertToEnum(o, SportType.class)),
    PLAYER_ID("playerId", TypeConverter::convertToLong);

    private final String field;
    private final Set<QueryOperator> operators;
    private final Function<Object, ?> convertingFunction;

    SearchableGameField(String field, Function<Object, ?> convertingFunction) {
        this.field = field;
        this.operators = QueryOperator.asSet();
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
