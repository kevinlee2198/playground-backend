package com.wilton.playground.api.search;

import com.wilton.playground.common.domain.search.QueryOperator;
import com.wilton.playground.game.domain.search.SearchableGameField;

import java.util.Collection;

public record SearchableFieldInformation(
        SearchableGameField field,
        Collection<QueryOperator> operators
) {
}
