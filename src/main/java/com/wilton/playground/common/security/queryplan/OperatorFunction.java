package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Predicate;

@FunctionalInterface
public interface OperatorFunction {
    Predicate apply(CriteriaBuilder cb, Path<?> path, Object value);
}
