package com.wilton.playground.common.security.queryplan;

import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.util.function.Function;

public sealed interface AttributeMapping<T> {
    record PathMapping<T>(Function<Root<T>, Path<?>> pathExtractor) implements AttributeMapping<T> {}

    record PredicateMapping<T>(PredicateFactory<T> factory) implements AttributeMapping<T> {}
}
