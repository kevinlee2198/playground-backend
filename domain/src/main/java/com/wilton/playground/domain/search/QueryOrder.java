package com.wilton.playground.domain.search;

public record QueryOrder(
        SearchableField field,
        QueryOrderOption orderOption
) {
}
