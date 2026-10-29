package com.wilton.playground.league.competition.event;

import java.util.List;

/**
 * Emitted after a league admin voids a confirmed result. The {@code GameResult} row is deleted as part of the
 * void (an audit row keeps the history), so listeners receive what they need: the winner that was standing and
 * the league teams that played, for standings and notifications.
 */
public record GameResultVoidedEvent(
        Long gameId,
        Long leagueId,
        Long actorId,
        String reason,
        Long winnerTeamInstanceId,
        List<Long> sourceLeagueTeamIds) {}
