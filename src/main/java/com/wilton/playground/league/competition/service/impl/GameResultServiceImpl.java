package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOutcomeService;
import com.wilton.playground.core.service.ParticipantMetadataService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.GameResultStateRules;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.competition.service.dto.ReportWithScoreInput;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.ScoreErrorCode;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.ScoreValidationException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.exception.TeamScoreException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameResultServiceImpl implements GameResultService {

    private static final Logger log = LoggerFactory.getLogger(GameResultServiceImpl.class);
    private static final String CAPTAIN_OR_ADMIN = "LEAGUE_CAPTAIN_OR_ADMIN";
    private static final String ADMIN = "LEAGUE_ADMIN";

    private final GameRepository gameRepository;
    private final GameResultRepository gameResultRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeagueRepository leagueRepository;
    private final GameOutcomeService gameOutcomeService;
    private final ParticipantMetadataService participantMetadataService;
    private final LeaguePermissionContext permissionContext;
    private final LeaguePrincipalAttributes principalAttributes;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameLifecycleService gameLifecycleService;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    public GameResultServiceImpl(
            GameRepository gameRepository,
            GameResultRepository gameResultRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeagueRepository leagueRepository,
            GameOutcomeService gameOutcomeService,
            ParticipantMetadataService participantMetadataService,
            LeaguePermissionContext permissionContext,
            LeaguePrincipalAttributes principalAttributes,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher,
            LeagueGameReadGate leagueGameReadGate,
            GameLifecycleService gameLifecycleService,
            GameResultAuditRepository gameResultAuditRepository,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameResultRepository = gameResultRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.leagueRepository = leagueRepository;
        this.gameOutcomeService = gameOutcomeService;
        this.participantMetadataService = participantMetadataService;
        this.permissionContext = permissionContext;
        this.principalAttributes = principalAttributes;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameLifecycleService = gameLifecycleService;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public GameResult report(Long gameId, PlaygroundPrincipal principal) {
        // Lock order is game -> game_result; the gate's read then returns this same managed instance.
        gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        Game game = leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.REPORT,
                CAPTAIN_OR_ADMIN);
        requireReportableStatus(game);
        return doReport(game, league, principal);
    }

    @Override
    @Transactional
    public GameResult reportWithScore(Long gameId, ReportWithScoreInput scores, PlaygroundPrincipal principal) {
        // Lock order is game -> game_result; the gate's read then returns this same managed instance.
        gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        Game game = leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.REPORT,
                CAPTAIN_OR_ADMIN);
        requireReportableStatus(game);
        if (scores.sport() != game.getSportType()) {
            throw new ScoreValidationException(
                    ScoreErrorCode.SPORT_MISMATCH,
                    "Score input sport " + scores.sport() + " does not match game sport " + game.getSportType());
        }

        List<ReportWithScoreInput.TeamScore> teamScores = scores.teamScores();
        if (teamScores == null || teamScores.size() != 2) {
            throw new ScoreValidationException(
                    ScoreErrorCode.WRONG_TEAM_COUNT,
                    "Expected exactly 2 team-score entries, got " + (teamScores == null ? 0 : teamScores.size()));
        }

        Set<Long> gameTeamInstanceIds = new HashSet<>();
        for (TeamInstance ti : teamInstances) {
            gameTeamInstanceIds.add(ti.getId());
        }

        // Validate (negative / duplicate / not-on-game) and write metadata in a single pass.
        Set<Long> seenTeamInstanceIds = new HashSet<>();
        for (ReportWithScoreInput.TeamScore entry : teamScores) {
            if (entry.value() < 0) {
                throw new TeamScoreException(
                        ScoreErrorCode.NEGATIVE_SCORE,
                        entry.teamInstanceId(),
                        "Score value cannot be negative for team_instance " + entry.teamInstanceId());
            }
            if (!seenTeamInstanceIds.add(entry.teamInstanceId())) {
                throw new TeamScoreException(
                        ScoreErrorCode.DUPLICATE_TEAM,
                        entry.teamInstanceId(),
                        "team_instance " + entry.teamInstanceId() + " appears more than once");
            }
            if (!gameTeamInstanceIds.contains(entry.teamInstanceId())) {
                throw new TeamScoreException(
                        ScoreErrorCode.TEAM_NOT_ON_GAME,
                        entry.teamInstanceId(),
                        "team_instance " + entry.teamInstanceId() + " does not belong to game " + gameId);
            }
            participantMetadataService.updateTeamAggregateScore(entry.teamInstanceId(), scores.sport(), entry.value());
        }

        // Share the same lock + winner derivation + event publish as report().
        return doReport(game, league, principal);
    }

    /** Callers have already run the {@code REPORT} authorization check, before any score write. */
    private GameResult doReport(Game game, League league, PlaygroundPrincipal principal) {
        Long gameId = game.getId();
        // Pessimistic write lock: serialises against a concurrent confirm() on the same row so a
        // re-report cannot wipe an already-committed confirmation by overwriting confirmedAt to null.
        GameResult result = gameResultRepository.findWithLockById(gameId).orElseGet(() -> {
            GameResult fresh = new GameResult();
            fresh.setId(gameId);
            return fresh;
        });
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }

        if (gameOutcomeService.getGameWinner(gameId).isEmpty()) {
            throw new ScoreNotEnteredException(gameId);
        }

        Instant now = Instant.now();
        result.setReportedById(principal.id());
        result.setReportedAt(now);
        // Re-report clears any prior unconfirmed report state — keeps the row consistent.
        result.setConfirmedById(null);
        result.setConfirmedAt(null);
        GameResult saved = gameResultRepository.save(result);

        eventPublisher.publishEvent(new GameResultReportedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        gameEventPublisher.publishResultChanged(gameId);
        log.debug("Reported result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    @Override
    @Transactional
    public ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal) {
        // Lock order is game -> game_result -> team_instance; every check below re-runs under both locks.
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.CONFIRM,
                CAPTAIN_OR_ADMIN);

        // Pessimistic write lock: serialises against a concurrent dispute() (which deletes the row)
        // and a concurrent re-report — confirm reads, mutates, and writes a single row, and we want
        // any other writer for that row to wait its turn rather than racing.
        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        // A forfeit row is confirmed by construction, so the terminal statuses are answered before the confirmed
        // check; FINALIZED is not, since a second confirm on a finalized game must report AlreadyConfirmed.
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.isReportableStatus(game.getGameStatus())) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (Objects.equals(result.getReportedById(), principal.id()) && !isLeagueAdmin(principal, league)) {
            throw new SelfConfirmBlockedException(gameId, principal.id());
        }
        // Scores stay editable between report and confirm, so the winner is derived again now.
        if (gameOutcomeService.getGameWinner(gameId).isEmpty()) {
            throw new ScoreNotEnteredException(gameId);
        }

        Instant now = Instant.now();
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        GameResult saved = gameResultRepository.save(result);
        Game finalized = gameLifecycleService.finalizeForConfirmedResult(gameId);

        eventPublisher.publishEvent(
                new GameResultConfirmedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        log.debug("Confirmed result for game {} by user {}", gameId, principal.id());
        return new ConfirmedGameResult(saved, finalized);
    }

    @Override
    @Transactional
    public Game dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        // Lock order is game -> game_result; every check below re-runs under both locks.
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.DISPUTE,
                CAPTAIN_OR_ADMIN);

        // Authorize first, then consume the per-(game, user) bucket — a non-member's misclicks
        // shouldn't burn their own dispute quota for that game.
        rateLimiter.tryConsumeOrThrow("disputeGameResult:" + gameId + ":" + principal.id(), 1);

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        // A forfeit row is confirmed by construction, so the terminal statuses are answered before the confirmed
        // check; FINALIZED is not, since a confirmed result on a FINALIZED game must report AlreadyConfirmed.
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.canDispute(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = gameOutcomeService.getGameWinner(gameId).orElse(null);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.DISPUTE,
                principal.id(),
                note,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(result, winnerTeamInstanceId)));
        Long reportedById = result.getReportedById();
        gameResultRepository.delete(result);

        eventPublisher.publishEvent(
                new GameResultDisputedEvent(gameId, league.getId(), principal.id(), reportedById, note));
        gameEventPublisher.publishResultChanged(gameId);
        log.debug("Disputed result for game {} by user {}", gameId, principal.id());
        return game;
    }

    @Override
    @Transactional
    public Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal) {
        // Lock order is game -> game_result; every check below re-runs under both locks.
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.VOID,
                ADMIN);

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        if (result.getConfirmedAt() == null) {
            throw new GameResultNotConfirmedException(gameId);
        }
        if (!GameResultStateRules.canVoid(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = gameOutcomeService.getGameWinner(gameId).orElse(null);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.VOID,
                principal.id(),
                reason,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(result, winnerTeamInstanceId)));
        gameResultRepository.delete(result);
        // The row must be gone before unfinalize: the finalization hook then finds nothing to audit or clear,
        // so a void leaves exactly one audit row (VOID).
        gameResultRepository.flush();
        Game unfinalized = gameLifecycleService.unfinalizeForVoidedResult(gameId, principal.id());

        List<Long> sourceLeagueTeamIds = teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
        // gameEvents gets its push from unfinalizeForVoidedResult (GameResultsUnfinalizedEvent), not from here.
        eventPublisher.publishEvent(new GameResultVoidedEvent(
                gameId, league.getId(), principal.id(), reason, winnerTeamInstanceId, sourceLeagueTeamIds));
        log.debug("Voided result for game {} by user {}", gameId, principal.id());
        return unfinalized;
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private static void requireReportableStatus(Game game) {
        // CANCELLED and FORFEITED are terminal — neither accepts a report. FINALIZED gating for report is not
        // enforced here yet.
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(game.getId(), game.getGameStatus());
        }
    }

    /**
     * Runs the Cerbos check and translates a denial into a typed {@link
     * InsufficientLeagueRoleException} (carrying the leagueId) so the controller maps it to the
     * {@code InsufficientLeagueRoleError} union member, instead of a raw {@code AccessDeniedException}
     * escaping as a top-level FORBIDDEN error outside the result union.
     */
    private void assertGameResultAllowed(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            Long leagueId,
            PlaygroundResourceAction action,
            String requiredRole) {
        try {
            permissionContext.assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(leagueId, requiredRole);
        }
    }

    private boolean isLeagueAdmin(PlaygroundPrincipal principal, League league) {
        Set<Long> orgAdminIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS,
                () -> principalAttributes.loadOrgAdminIds(principal.id()));
        if (orgAdminIds.contains(league.getOrganizationId())) {
            return true;
        }
        Map<Long, LeagueRole> roles = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> principalAttributes.loadLeagueRoles(principal.id()));
        return LeagueRole.ADMIN == roles.get(league.getId());
    }

    private PermissionResource gameResultResource(Long gameId, League league, List<TeamInstance> teamInstances) {
        // teamIds: LeagueTeam.id values (via TeamInstance.sourceTeamId), enabling the
        // team_captain_for_game derived role to match against principal.captainOfLeagueTeamIds.
        List<Long> sourceTeamIds = teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
        return permissionContext.gameResultResource(gameId, league, sourceTeamIds);
    }
}
