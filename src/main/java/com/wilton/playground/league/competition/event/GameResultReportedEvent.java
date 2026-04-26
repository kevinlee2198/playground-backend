package com.wilton.playground.league.competition.event;

/**
 * Emitted after a participant reports a game result. PR 11's notification listener fans out to
 * the opposing team's captain only (notification #16) — the listener resolves opposing-team
 * captains by joining {@code Game} → {@code TeamInstance} → {@code LeagueTeam.captainUserId}
 * and excluding {@code reportedById}.
 */
public record GameResultReportedEvent(Long gameId, Long gameResultId, Long leagueId, Long reportedById) {}
