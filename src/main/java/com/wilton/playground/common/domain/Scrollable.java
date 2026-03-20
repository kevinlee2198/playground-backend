package com.wilton.playground.common.domain;

import org.springframework.data.domain.Limit;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Sort;

public record Scrollable(ScrollPosition position, Limit limit, Sort sort) {
    private static final int INTERNAL_DEFAULT_LIMIT = 1_000;

    public static Scrollable unbounded() {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(INTERNAL_DEFAULT_LIMIT), Sort.by("id"));
    }

    public static Scrollable ofSize(int size) {
        return new Scrollable(ScrollPosition.keyset(), Limit.of(size), Sort.by("id"));
    }

    public Scrollable withPosition(ScrollPosition newPosition) {
        return new Scrollable(newPosition, limit, sort);
    }
}
