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

    private static final Set<QueryOperator> queryOperatorSet = Set.of(QueryOperator.values());

    public static Set<QueryOperator> asSet() {
        return queryOperatorSet;
    }
}
