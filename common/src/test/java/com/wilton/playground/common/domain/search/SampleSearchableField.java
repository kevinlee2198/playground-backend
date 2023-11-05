package com.wilton.playground.common.domain.search;

import java.util.Set;
import java.util.function.Function;

public enum SampleSearchableField implements SearchableField {
    NAME("name", QueryOperator.getStringQueryOperators(), TypeConverter::convertToString),
    AGE("age", QueryOperator.getNumericQueryOperators(), TypeConverter::convertToInteger);

    private final String field;
    private final Set<QueryOperator> operators;
    private final Function<Object, ?> convertingFunction;

    SampleSearchableField(String field, Set<QueryOperator> operators, Function<Object, ?> convertingFunction) {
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
