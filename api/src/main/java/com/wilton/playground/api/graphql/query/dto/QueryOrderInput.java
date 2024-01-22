package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOrderOption;
import com.wilton.playground.game.search.SearchableGameField;

/**
 * Specifies results in the query should be ordered
 */
public interface QueryOrderInput {
    /**
     * @return field to be ordered
     */
    SearchableGameField field();

    /**
     * @return way to order the field
     */
    QueryOrderOption order();
}
