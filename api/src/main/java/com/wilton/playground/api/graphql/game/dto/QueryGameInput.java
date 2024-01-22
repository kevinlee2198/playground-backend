package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.api.graphql.query.dto.AbstractQueryEntityInput;

import java.util.List;

public class QueryGameInput extends AbstractQueryEntityInput {
    private List<GameApiFilter> filters;
    private List<QueryGameOrderInput> order;

    @Override
    public List<GameApiFilter> filters() {
        return filters;
    }

    public void setFilters(List<GameApiFilter> filters) {
        this.filters = filters;
    }

    @Override
    public List<QueryGameOrderInput> order() {
        return order;
    }

    public void setOrder(List<QueryGameOrderInput> order) {
        this.order = order;
    }
}
