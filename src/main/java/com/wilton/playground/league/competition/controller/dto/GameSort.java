package com.wilton.playground.league.competition.controller.dto;

/**
 * Sort order for {@code Season.games}. Mirrors the {@code GameSort} GraphQL enum in
 * {@code league-common.graphqls}. Each value maps to a primary game attribute with {@code id} as a
 * same-direction secondary key so keyset pagination stays stable across equal timestamps.
 */
public enum GameSort {
    SCHEDULED_AT_ASC,
    SCHEDULED_AT_DESC,
    CREATED_AT_DESC
}
