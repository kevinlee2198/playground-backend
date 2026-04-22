package com.wilton.playground.league.competition.event;

import com.wilton.playground.league.competition.domain.SeasonStatus;

public record SeasonStatusChangedEvent(
        Long seasonId, Long leagueId, SeasonStatus previousStatus, SeasonStatus newStatus, Long changedById) {}
