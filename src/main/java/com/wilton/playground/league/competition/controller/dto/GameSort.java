package com.wilton.playground.league.competition.controller.dto;

import com.wilton.playground.common.api.GraphQLScrollUtil;
import java.util.Objects;
import org.springframework.data.domain.Sort;

public enum GameSort {
    SCHEDULED_AT_ASC,
    SCHEDULED_AT_DESC,
    CREATED_AT_DESC;

    public static Sort toSort(GameSort sort) {
        GameSort effective = Objects.requireNonNullElse(sort, SCHEDULED_AT_ASC);
        return switch (effective) {
            case SCHEDULED_AT_ASC ->
                Sort.by("startDate").ascending().and(Sort.by("id").ascending());
            case SCHEDULED_AT_DESC ->
                Sort.by("startDate").descending().and(Sort.by("id").descending());
            case CREATED_AT_DESC -> GraphQLScrollUtil.NEWEST_FIRST;
        };
    }
}
