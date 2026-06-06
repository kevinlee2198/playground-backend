package com.wilton.playground.league.competition.event;

/**
 * Emitted after {@code LeagueScheduleService.createScheduledGame} commits a new league-scoped
 * Game. {@code seasonId} is nullable when the game is scheduled at the league level without a
 * season. PR 8 will introduce a separate {@code GroupGameScheduledEvent} for group-scope games.
 */
public record GameScheduledEvent(Long gameId, Long leagueId, Long seasonId, Long scheduledById) {}
