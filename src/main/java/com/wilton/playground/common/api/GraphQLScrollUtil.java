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

    public static ScrollPosition defaultScrollPosition(ScrollSubrange subrange) {
        return subrange.position().orElse(ScrollPosition.offset());
    }

    public static Limit defaultLimit() {
        return Limit.of(DEFAULT_LIMIT);
    }

    public static Limit defaultLimit(ScrollSubrange subrange) {
        return Limit.of(subrange.count().orElse(DEFAULT_LIMIT));
    }
}
