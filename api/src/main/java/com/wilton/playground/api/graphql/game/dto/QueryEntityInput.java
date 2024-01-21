package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.api.graphql.query.dto.ApiFilter;

import java.util.List;

// todo - convert to record
public class QueryEntityInput {
    private List<ApiFilter> filters;
    private Integer first;
    private Integer after;

    public QueryEntityInput() {
    }

    public QueryEntityInput(List<ApiFilter> filters, Integer first, Integer after) {
        this.filters = filters;
        this.first = first;
        this.after = after;
    }

    public List<ApiFilter> filters() {
        return filters;
    }

    public void setFilters(List<ApiFilter> filters) {
        this.filters = filters;
    }

    public Integer first() {
        return first;
    }

    public void setFirst(Integer first) {
        this.first = first;
    }

    public Integer after() {
        return after;
    }

    public void setAfter(Integer after) {
        this.after = after;
    }
}
