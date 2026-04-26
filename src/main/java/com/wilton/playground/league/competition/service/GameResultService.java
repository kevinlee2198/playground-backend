package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.GameResult;

/**
 * Two-step report → confirm flow for league game results, plus dispute. Forfeit is handled
 * separately on {@link LeagueScheduleService} since it is admin-driven and writes the
 * {@code GameResult} row inline with a status transition.
 */
public interface GameResultService {

    /**
     * Records the report. The implied winner is derived from the sport-specific score via
     * {@code GameOutcomeService} — when no winner can be determined,
     * {@code ScoreNotEnteredException} is thrown. Idempotent re-report (replacing the prior
     * unconfirmed report) is allowed; once confirmed, re-report throws
     * {@code GameResultAlreadyConfirmedException}.
     */
    GameResult report(Long gameId, PlaygroundPrincipal principal);

    /**
     * Confirms a previously reported result. Captains may not confirm their own report
     * ({@code SelfConfirmBlockedException}); league admins bypass that rule. Already-confirmed
     * results throw {@code GameResultAlreadyConfirmedException}.
     */
    GameResult confirm(Long gameId, PlaygroundPrincipal principal);

    /**
     * Hard-deletes the {@code GameResult} row, kicking the game back to "no result on record"
     * so a fresh report can land. Rate-limited 1 / 24h per {@code (gameId, userId)} via
     * {@code LeagueRateLimiter}.
     */
    void dispute(Long gameId, String note, PlaygroundPrincipal principal);
}
