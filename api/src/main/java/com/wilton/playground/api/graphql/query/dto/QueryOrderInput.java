package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOrderOption;
import com.wilton.playground.domain.search.SearchableField;

// todo - convert to record
public class QueryOrderInput {
    private SearchableField field;
    private QueryOrderOption order;

    public QueryOrderInput() {
    }

    public QueryOrderInput(SearchableField field, QueryOrderOption order) {
        this.field = field;
        this.order = order;
    }

    public SearchableField field() {
        return field;
    }

    public void setField(SearchableField field) {
        this.field = field;
    }

    public QueryOrderOption order() {
        return order;
    }

    public void setOrder(QueryOrderOption order) {
        this.order = order;
    }
}
