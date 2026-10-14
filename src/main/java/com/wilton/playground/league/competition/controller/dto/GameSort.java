package com.wilton.playground.league.competition.controller.dto;

import org.springframework.data.domain.Sort;

/**
 * Sort order for {@code Season.games} and {@code Group.games}. Mirrors the {@code GameSort} GraphQL enum in
 * {@code league-common.graphqls}. Each value maps to a primary game attribute with {@code id} as a
 * same-direction secondary key so keyset pagination stays stable across equal timestamps.
 */
public enum GameSort {
    SCHEDULED_AT_ASC,
    SCHEDULED_AT_DESC,
    CREATED_AT_DESC;

    /** Keyset-safe {@code Game} sort for {@code Season.games} / {@code Group.games}; null → schema default. */
    public static Sort toSort(GameSort sort) {
        GameSort effective = sort == null ? SCHEDULED_AT_ASC : sort;
        return switch (effective) {
            case SCHEDULED_AT_ASC ->
                Sort.by("startDate").ascending().and(Sort.by("id").ascending());
            case SCHEDULED_AT_DESC ->
                Sort.by("startDate").descending().and(Sort.by("id").descending());
            case CREATED_AT_DESC ->
                Sort.by("createdDate").descending().and(Sort.by("id").descending());
        };
    }
}
