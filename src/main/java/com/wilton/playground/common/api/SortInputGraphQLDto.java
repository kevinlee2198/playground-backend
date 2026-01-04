package com.wilton.playground.common.api;

import org.springframework.data.domain.Sort.Direction;

public interface SortInputGraphQLDto {
    SortFieldGraphQLDto field();

    Direction direction();
}
