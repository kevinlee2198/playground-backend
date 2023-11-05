package com.wilton.playground.common.domain.search;

import java.util.Set;
import java.util.function.Function;

/**
 * Represents a field on an entity that can be searched
 */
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

    /**
     * Converts an object into the type of the entity field
     * @return the object as the type of the entity field
     * @param <R> the type of the searchable field
     */
    <R> Function<Object, R> getConvertingFunction();
}
