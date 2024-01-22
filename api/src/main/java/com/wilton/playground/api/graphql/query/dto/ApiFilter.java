package com.wilton.playground.api.graphql.query.dto;

import com.wilton.playground.domain.search.QueryOperator;
import com.wilton.playground.domain.search.SearchableField;

public interface ApiFilter {
    /**
     * @return the field to be filtered
     */
    SearchableField field();

    /**
     * @return operation applied on the field
     */
    QueryOperator operator();

    /**
     * @return value to be applied on the field
     */
    Object value();
}
