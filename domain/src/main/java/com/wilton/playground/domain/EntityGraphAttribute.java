package com.wilton.playground.domain;

/**
 * Used with the spring-data-jpa-entity-graph library
 * Attribute that should be traversed (eagerly fetched)
 */
public interface EntityGraphAttribute {
    /**
     *
     * @return path to the entity attribute
     */
    String[] path();
}
