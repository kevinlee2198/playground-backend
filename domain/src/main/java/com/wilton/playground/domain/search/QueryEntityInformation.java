package com.wilton.playground.domain.search;

import java.util.List;
import java.util.Set;

public record QueryEntityInformation<E extends SearchableField> (
        Set<AbstractFilter<E>> filters,
        List<QueryOrder> order,
        Integer size
) {
}
