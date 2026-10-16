package com.wilton.playground.league.shared.domain;

/** What a {@code reportGameIssue} report is about. Mirrors the GraphQL {@code GameIssueConcernType} enum. */
public enum GameIssueConcernType {
    INCORRECT_SCORE,
    INCORRECT_SCHEDULE,
    INCORRECT_ROSTER,
    CONDUCT,
    OTHER
}
