package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGameRequest;
import com.wilton.playground.league.competition.service.dto.CreateScheduledGamesServiceResult;
import java.time.Instant;
import java.util.List;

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
     * Bulk-schedules up to {@link #MAX_SCHEDULED_GAMES_BATCH} games in one call. Each row runs in
     * its own {@code REQUIRES_NEW} transaction so a per-row failure surfaces as the row's
     * {@code error} without aborting siblings. Returns one {@link CreateScheduledGamesServiceResult.Item}
     * per input request, in the same order. Throws {@code BatchCapExceededException} when the
     * input is empty or exceeds the cap.
     */
    CreateScheduledGamesServiceResult createScheduledGames(
            List<CreateScheduledGameRequest> requests, PlaygroundPrincipal principal);

    /** Server-enforced per-call cap for {@link #createScheduledGames}. */
    int MAX_SCHEDULED_GAMES_BATCH = 50;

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

    /**
     * Admin-forced forfeit. Sets {@code Game.gameStatus = FORFEITED} and atomically writes a
     * {@code GameResult} with the admin as both reporter and confirmer (bypassing the report /
     * confirm two-step). The {@code winnerTeamInstanceId} must belong to the game; the losing
     * side is the other {@code TeamInstance}. {@code FORFEITED} and {@code CANCELLED} games
     * cannot be forfeited again.
     */
    Game forfeitGame(Long gameId, Long winnerTeamInstanceId, PlaygroundPrincipal principal);

    /**
     * Re-copies the current {@code LeagueTeam} name + color + active roster onto a Game's
     * {@code TeamInstance}. Used after a team renames mid-season so freshly-rendered Games
     * reflect the change without rewriting historical Games.
     */
    TeamInstance refreshTeamInstanceFromTeam(Long teamInstanceId, PlaygroundPrincipal principal);
}
