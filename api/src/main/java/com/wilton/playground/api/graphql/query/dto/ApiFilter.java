package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOperator;

// todo - convert to record
public class ApiFilter {
    private String field;
    private QueryOperator operator;
    private Object value;

    public ApiFilter() {
    }

    public ApiFilter(String field, QueryOperator operator, Object value) {
        this.field = field;
        this.operator = operator;
        this.value = value;
    }

    public String field() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public QueryOperator operator() {
        return operator;
    }

    public void setOperator(QueryOperator operator) {
        this.operator = operator;
    }

    public Object value() {
        return value;
    }

    public void setValue(Object value) {
        this.value = value;
    }
}
