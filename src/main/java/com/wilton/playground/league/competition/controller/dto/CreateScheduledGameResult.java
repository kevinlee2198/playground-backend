package com.wilton.playground.league.competition.controller.dto;

/**
 * Java mirror of the {@code CreateScheduledGameResult} GraphQL union — the response type for both
 * {@code createScheduledGame} (single-row) and the per-row {@code result} of
 * {@code createScheduledGames}. A non-sealed marker interface (the unnamed-module sealing
 * constraint disallows {@code permits} for permitted types in a different package); the schema
 * union and the controller's {@code mapCreateScheduledGameError} switch together still pin the
 * exhaustive set, but the compiler can't enforce it from this side. Implemented by
 * {@code CreateScheduledGameResponseGraphQLDto} plus the per-row error records in
 * {@code dto/error/}.
 */
public interface CreateScheduledGameResult {}
