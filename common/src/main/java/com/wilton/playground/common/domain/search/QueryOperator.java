package com.wilton.playground.common.domain.search;

import java.util.Set;

public enum QueryOperator {
    EQUALS,
    NOT_EQUALS,
    GREATER_THAN,
    GREATER_THAN_OR_EQUALS,
    LESS_THAN,
    LESS_THAN_OR_EQUALS,
    IN,
    LIKE;

    private static final Set<QueryOperator> numericQueryOperators = Set.of(
            EQUALS, NOT_EQUALS, GREATER_THAN, GREATER_THAN_OR_EQUALS, LESS_THAN, LESS_THAN_OR_EQUALS, IN
    );
    private static final Set<QueryOperator> stringQueryOperators = Set.of(EQUALS, NOT_EQUALS, IN, LIKE);

    public static Set<QueryOperator> getNumericQueryOperators() {
        return numericQueryOperators;
    }

    public static Set<QueryOperator> getStringQueryOperators() {
        return stringQueryOperators;
    }

    public static boolean isNumberOperator(QueryOperator operator) {
        return numericQueryOperators.contains(operator);
    }

    public static boolean isStringQueryOperator(QueryOperator operator) {
        return stringQueryOperators.contains(operator);
    }
}
