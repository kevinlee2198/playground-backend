package com.wilton.playground.league.competition.event;

import java.util.List;

public record LeagueTeamRosterChangedEvent(
        Long teamId, Long leagueId, List<Long> addedPlayerIds, List<Long> removedPlayerIds, Long changedById) {}
