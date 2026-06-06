package com.wilton.playground.league.competition.controller.dto.error;

import com.wilton.playground.common.shared.GameStatus;

/**
 * Member of the report/confirm result unions — the game's status ({@code gameStatus}, e.g.
 * {@code CANCELLED}) does not allow result actions, so clients should not surface report/confirm
 * affordances for it.
 */
public record GameNotReportableError(String message, Long gameId, GameStatus gameStatus) {}
