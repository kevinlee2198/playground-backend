package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;

/**
 * Schedules league-scoped Games. Each scheduled Game is stamped with {@code leagueId} (and
 * optionally {@code seasonId}) on the core {@code Game} row, and gets two {@code TeamInstance}
 * rows whose {@code sourceTeamId} + {@code color} are copied from the corresponding
 * {@code LeagueTeam} so post-rename / post-archive history stays intact.
 *
 * <p>Reschedule, cancel, forfeit, and refresh operations land in subsequent commits of PR 7
 * step D.
 */
public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);
}
