package com.wilton.playground.common.api;

import java.util.List;
import org.apache.commons.collections4.CollectionUtils;
import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.query.ScrollSubrange;

public final class GraphQLScrollUtil {
    private static final int DEFAULT_LIMIT = 20;

    private GraphQLScrollUtil() {}

    public static <T extends SortInputGraphQLDto> Sort buildSort(@Nullable List<T> sortInputs) {
        Sort primarySort = Sort.unsorted();

        if (CollectionUtils.isNotEmpty(sortInputs)) {
            for (SortInputGraphQLDto input : sortInputs) {
                Sort.Order order =
                        new Sort.Order(input.direction(), input.field().getEntityProperty());
                primarySort = primarySort.and(Sort.by(order));
            }
        }

        return primarySort;
    }

    public static ScrollPosition defaultKeysetPosition(ScrollSubrange subrange) {
        return subrange.position().orElse(ScrollPosition.keyset());
    }

    public static Limit defaultLimit() {
        return Limit.of(DEFAULT_LIMIT);
    }

    public static Limit defaultLimit(ScrollSubrange subrange) {
        return Limit.of(subrange.count().orElse(DEFAULT_LIMIT));
    }
}
