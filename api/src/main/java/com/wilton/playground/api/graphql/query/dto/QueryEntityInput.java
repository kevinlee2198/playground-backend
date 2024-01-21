package com.wilton.playground.api.graphql.query.dto;

import java.util.List;

// todo - convert to record
public class QueryEntityInput {
    private List<ApiFilter> filters;
    private List<QueryOrderInput> order;
    private String relayCursor;
    private Integer size;

    public QueryEntityInput() {
    }

    public List<ApiFilter> filters() {
        return filters;
    }

    public void setFilters(List<ApiFilter> filters) {
        this.filters = filters;
    }

    public List<QueryOrderInput> order() {
        return order;
    }

    public void setOrder(List<QueryOrderInput> order) {
        this.order = order;
    }

    public String relayCursor() {
        return relayCursor;
    }

    public void setRelayCursor(String relayCursor) {
        this.relayCursor = relayCursor;
    }

    public Integer size() {
        return size;
    }

    public void setSize(Integer size) {
        this.size = size;
    }
}
