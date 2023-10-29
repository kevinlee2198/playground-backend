package com.wilton.playground.common.domain.search;

import java.util.Set;

public interface SearchableField {
    /**
     *
     * @return the name of the column in db
     */
    String getField();

    /**
     *
     * @return operators that are accepted for this field
     */
    Set<QueryOperator> getOperators();
}
