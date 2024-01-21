package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOrderOption;

// todo - convert to record
public class QueryOrderInput {
    private String field;
    private QueryOrderOption order;

    public QueryOrderInput() {
    }

    public QueryOrderInput(String field, QueryOrderOption order) {
        this.field = field;
        this.order = order;
    }

    public String field() {
        return field;
    }

    public void setField(String field) {
        this.field = field;
    }

    public QueryOrderOption order() {
        return order;
    }

    public void setOrder(QueryOrderOption order) {
        this.order = order;
    }
}
