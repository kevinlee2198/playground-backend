package com.wilton.playground.league.competition.event;

/**
 * Emitted after a captain or league admin disputes an unconfirmed report. The {@code GameResult} row is
 * deleted as part of the dispute (an audit row keeps the history), so listeners receive the ids they need,
 * including the reporter captured before the delete, and the optional note.
 */
public record GameResultDisputedEvent(Long gameId, Long leagueId, Long disputedById, Long reportedById, String note) {}
