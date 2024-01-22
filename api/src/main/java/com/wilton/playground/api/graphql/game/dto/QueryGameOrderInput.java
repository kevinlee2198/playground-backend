package com.wilton.playground.api.graphql.game.dto;

import com.wilton.playground.api.graphql.query.dto.AbstractQueryOrderInput;
import com.wilton.playground.game.search.SearchableGameField;

public class QueryGameOrderInput extends AbstractQueryOrderInput {
    private SearchableGameField field;

    @Override
    public SearchableGameField field() {
        return field;
    }

    public void setField(SearchableGameField field) {
        this.field = field;
    }
}
