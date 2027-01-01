package com.wilton.playground.common.api;

import com.wilton.playground.common.exception.InvalidRequestException;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;
import org.springframework.graphql.data.query.ScrollSubrange;
import org.springframework.util.CollectionUtils;

public final class GraphQLScrollUtil {
    public static final Sort NEWEST_FIRST = Sort.by("createdDate", "id").descending();

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private GraphQLScrollUtil() {}

    public static <T extends SortInputGraphQLDto> Sort buildSort(List<T> sortInputs) {
        Sort primarySort = Sort.unsorted();

        if (!CollectionUtils.isEmpty(sortInputs)) {
            for (SortInputGraphQLDto input : sortInputs) {
                Sort.Order order =
                        new Sort.Order(input.direction(), input.field().getEntityProperty());
                primarySort = primarySort.and(Sort.by(order));
            }
        }

        return primarySort;
    }

    public static ScrollPosition defaultKeysetPosition(ScrollSubrange subrange) {
        return subrange.position()
                .orElseGet(() -> subrange.forward()
                        ? ScrollPosition.keyset()
                        : ScrollPosition.keyset().backward());
    }

    public static Limit defaultLimit() {
        return Limit.of(DEFAULT_LIMIT);
    }

    public static Limit defaultLimit(ScrollSubrange subrange) {
        int asked = subrange.count().orElse(DEFAULT_LIMIT);
        if (asked == 0) {
            throw new InvalidRequestException();
        }
        return Limit.of(Math.min(asked, MAX_LIMIT));
    }
}
