package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.LeagueGameCapabilities;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import java.util.Map;
import java.util.Set;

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
     * {@code GameResultAlreadyConfirmedException}. A CANCELLED, FORFEITED or owner-FINALIZED game with no confirmed
     * row throws {@code GameNotReportableException}.
     */
    GameResult report(Long gameId, PlaygroundPrincipal principal);

    /**
     * Atomic alternative to {@link #report} for clients that have score data at report time.
     * Validates {@code scores} against the game's sport and {@code TeamInstance} membership,
     * writes the per-team aggregate score field via {@code ParticipantMetadataService}, then
     * delegates to {@link #report} so the same Cerbos check, locking, and event publication
     * apply. The two-step flow ({@code updateTeamMetadata} then {@code reportGameResult})
     * remains available for clients that enter scores incrementally.
     */
    GameResult reportWithScore(Long gameId, ReportWithScoreInput scores, PlaygroundPrincipal principal);

    /**
     * Confirms a previously reported result and moves the game to FINALIZED in the same transaction.
     * Locks the game, then the result row, and re-checks state under both locks. A missing or unreadable
     * game throws {@code GameNotFoundException}; the row checks run before the status check, so a second
     * confirm of a now-FINALIZED game throws {@code GameResultAlreadyConfirmedException} (no row:
     * {@code GameResultNotReportedException}). A game that is CANCELLED, FORFEITED or FINALIZED with an
     * unconfirmed row throws {@code GameNotReportableException}. Captains may not confirm their own
     * report ({@code SelfConfirmBlockedException}); league admins bypass that rule. Tied scores throw
     * {@code ScoreNotEnteredException}.
     */
    ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal);

    /**
     * Rejects an unconfirmed report: writes a {@code DISPUTE} audit row (actor, note, snapshot), deletes the
     * {@code GameResult} row so a fresh report can land, and returns the game. Locks the game, then the result
     * row, and re-checks state under both locks. A missing or unreadable game throws
     * {@code GameNotFoundException}; a caller who is neither a captain of a team in the game nor a league admin
     * throws {@code InsufficientLeagueRoleException}. Rate-limited 1 / 24h per {@code (gameId, userId)} via
     * {@code LeagueRateLimiter}. No row throws {@code GameResultNotReportedException}; a CANCELLED or FORFEITED
     * game throws {@code GameNotReportableException}; a confirmed row throws
     * {@code GameResultAlreadyConfirmedException}; any other state {@link GameResultStateRules#canDispute}
     * rejects (an owner-FINALIZED game) throws {@code GameNotReportableException}.
     */
    Game dispute(Long gameId, String note, PlaygroundPrincipal principal);

    /**
     * Voids a CONFIRMED result (league admins only): writes a {@code VOID} audit row (actor, reason, winner,
     * snapshot), deletes the {@code GameResult} row and unfinalizes the game back to COMPLETE so a fresh report
     * can land. Locks the game, then the result row, and re-checks state under both locks. A missing or
     * unreadable game throws {@code GameNotFoundException}; a caller who is not a league admin throws
     * {@code InsufficientLeagueRoleException}. No row throws {@code GameResultNotReportedException}; an
     * unconfirmed row throws {@code GameResultNotConfirmedException}; any other state
     * {@link GameResultStateRules#canVoid} rejects (a forfeit, or a game that is not FINALIZED) throws
     * {@code GameNotReportableException}.
     */
    Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal);

    /**
     * The league capability flags of {@code Game.viewerCan} for each of {@code gameIds}, with one Cerbos batch for
     * everything not yet memoised on {@code principal}. A {@code null} principal, a game without a league and a game
     * whose league the viewer cannot read are all {@link LeagueGameCapabilities#NONE}, as is an unknown id. Concurrent
     * callers for the same game share one computation (single-flight). The {@code game:read} half of the mutations'
     * read gate is the caller's: the Game.viewerCan resolver passes only games the viewer can read.
     * Each flag is the Cerbos verdict ANDed with the state rules the matching mutation enforces
     * ({@link GameResultStateRules}), so a true flag means the mutation does not fail on authorization or state.
     * Three cases are not mirrored: the dispute rate limit, which cannot be read without consuming a token; the plain
     * {@code report} mutation's {@code ScoreNotEnteredException} when no winner can be derived (the flag cannot tell
     * whether scores will come with the report); and {@code reportResult} stays false when an unconfirmed report
     * exists even though a re-report is allowed.
     */
    Map<Long, LeagueGameCapabilities> leagueGameCapabilities(Set<Long> gameIds, PlaygroundPrincipal principal);
}
