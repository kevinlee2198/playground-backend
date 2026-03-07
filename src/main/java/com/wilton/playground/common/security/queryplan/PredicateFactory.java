package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

@FunctionalInterface
public interface PredicateFactory<T> {
    Predicate create(CriteriaBuilder cb, Root<T> root, String operator, Object value);
}
