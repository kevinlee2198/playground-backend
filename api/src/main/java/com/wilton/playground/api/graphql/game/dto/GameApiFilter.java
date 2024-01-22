package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.api.graphql.query.dto.AbstractApiFilter;
import com.wilton.playground.domain.search.QueryOperator;
import com.wilton.playground.game.search.SearchableGameField;

public class GameApiFilter extends AbstractApiFilter {
    private SearchableGameField field;

    public GameApiFilter() {
    }

    public GameApiFilter(SearchableGameField field, QueryOperator operator, Object value) {
        super(operator, value);
        this.field = field;
    }

    @Override
    public SearchableGameField field() {
        return field;
    }

    public void setField(SearchableGameField field) {
        this.field = field;
    }
}
