package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import java.time.Instant;

/**
 * Schedules league-scoped Games. Each scheduled Game is stamped with {@code leagueId} (and
 * optionally {@code seasonId}) on the core {@code Game} row, and gets two {@code TeamInstance}
 * rows whose {@code sourceTeamId} + {@code color} are copied from the corresponding
 * {@code LeagueTeam} so post-rename / post-archive history stays intact.
 *
 * <p>Forfeit + refresh operations land in the next commit of PR 7 step D.
 */
public interface LeagueScheduleService {

    Game createScheduledGame(CreateScheduledGameRequest request, PlaygroundPrincipal principal);

    /**
     * Moves a scheduled Game to a new start instant. Only games still in the {@code SCHEDULED}
     * state may be rescheduled.
     */
    Game rescheduleGame(Long gameId, Instant newStartDate, PlaygroundPrincipal principal);

    /**
     * Cancels a scheduled Game by transitioning it to the {@code CANCELLED} terminal state.
     * Only games still in the {@code SCHEDULED} state may be cancelled.
     */
    Game cancelGame(Long gameId, PlaygroundPrincipal principal);
}
