package com.wilton.playground.domain.search;

public record QueryOrder(
        String field,
        QueryOrderOption orderOption
) {
}
