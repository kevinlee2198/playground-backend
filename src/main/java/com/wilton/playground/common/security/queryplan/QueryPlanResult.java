package com.wilton.playground.common.security.queryplan;

import org.springframework.data.jpa.domain.Specification;

public sealed interface QueryPlanResult<T> {
    record AlwaysAllowed<T>() implements QueryPlanResult<T> {}

    record AlwaysDenied<T>() implements QueryPlanResult<T> {}

    record Conditional<T>(Specification<T> specification) implements QueryPlanResult<T> {}
}
