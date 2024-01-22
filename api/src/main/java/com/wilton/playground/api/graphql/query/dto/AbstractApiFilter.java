package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOperator;

public abstract class AbstractApiFilter implements ApiFilter {
    private QueryOperator operator;
    private Object value;

    public AbstractApiFilter() {
    }

    public AbstractApiFilter(QueryOperator operator, Object value) {
        this.operator = operator;
        this.value = value;
    }

    @Override
    public QueryOperator operator() {
        return operator;
    }

    public void setOperator(QueryOperator operator) {
        this.operator = operator;
    }

    @Override
    public Object value() {
        return value;
    }

    public void setValue(Object value) {
        this.value = value;
    }
}
