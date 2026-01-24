package com.wilton.playground.common.api;

import java.util.List;
import org.apache.commons.collections4.CollectionUtils;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.query.ScrollSubrange;

public final class GraphQLScrollUtil {
    private static final int DEFAULT_LIMIT = 20;

    private GraphQLScrollUtil() {}

    /**
     * Helper to convert GraphQL input to Spring Data Sort
     */
    public static <T extends SortInputGraphQLDto> Sort buildSort(List<T> sortInputs) {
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

    /**
     * Returns the scroll position from the subrange, defaulting to offset-based pagination.
     *
     * <p>Use this for queries that use offset-based pagination (most standard queries).
     *
     * @param subrange the GraphQL scroll subrange containing cursor information
     * @return the scroll position, defaulting to offset-based if not specified
     */
    public static ScrollPosition defaultScrollPosition(ScrollSubrange subrange) {
        return subrange.position().orElse(ScrollPosition.offset());
    }

    /**
     * Returns the scroll position from the subrange, defaulting to keyset-based pagination.
     *
     * <p>Use this for queries that use keyset pagination with native queries (e.g., pg_trgm
     * similarity search, geospatial queries). Keyset pagination provides O(1) performance for deep
     * pagination compared to offset's O(n).
     *
     * @param subrange the GraphQL scroll subrange containing cursor information
     * @return the scroll position, defaulting to keyset-based if not specified
     * @see com.wilton.playground.common.repository.keyset.KeysetWindows
     */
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
