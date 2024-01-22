package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOrderOption;

public abstract class AbstractQueryOrderInput implements QueryOrderInput {
    private QueryOrderOption order;

    public QueryOrderOption order() {
        return order;
    }

    public void setOrder(QueryOrderOption order) {
        this.order = order;
    }
}
