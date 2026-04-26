package com.wilton.playground.league.competition.event;

import java.util.List;

/**
 * Batched roster delta for one team. {@code addedPlayerIds} and {@code removedPlayerIds} are
 * disjoint within a single event; {@code swapLeagueTeamPlayer} publishes both lists populated.
 */
public record LeagueTeamRosterChangedEvent(
        Long teamId, Long leagueId, List<Long> addedPlayerIds, List<Long> removedPlayerIds, Long changedById) {}
