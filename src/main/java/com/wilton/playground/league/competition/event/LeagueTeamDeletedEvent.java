package com.wilton.playground.league.competition.event;

/**
 * Emitted for both hard delete (no game references) and soft archive (team stamped on Games via
 * {@code TeamInstance.sourceTeamId}). {@code hardDeleted} distinguishes the two so downstream
 * listeners can decide whether to prune cached references or just mark them stale.
 */
public record LeagueTeamDeletedEvent(
        Long teamId, Long seasonId, Long leagueId, boolean hardDeleted, Long deletedById) {}
