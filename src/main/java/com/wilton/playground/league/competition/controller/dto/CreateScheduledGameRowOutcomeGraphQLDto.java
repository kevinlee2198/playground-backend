package com.wilton.playground.league.competition.controller.dto;

/**
 * One row in {@code createScheduledGames}'s result set. {@code rowIndex} echoes the 0-based
 * position in the input batch. {@code result} is the same union the single-row mutation returns
 * (either {@code CreateScheduledGameResponse} or one of the per-row error variants).
 */
public record CreateScheduledGameRowOutcomeGraphQLDto(int rowIndex, CreateScheduledGameResult result) {}
