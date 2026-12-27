package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.TeamInstanceRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueAuthRow;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.GameResultStateRules;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.OwnerArchiveGate.GameLeagueLock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameResultServiceImpl implements GameResultService {

    private static final Logger log = LoggerFactory.getLogger(GameResultServiceImpl.class);
    private static final String CAPTAIN_OR_ADMIN = "LEAGUE_CAPTAIN_OR_ADMIN";
    private static final String ADMIN = "LEAGUE_ADMIN";

    private final GameRepository gameRepository;
    private final GameResultRepository gameResultRepository;
    private final TeamInstanceRepository teamInstanceRepository;
    private final LeagueRepository leagueRepository;
    private final GameScoreService gameScoreService;
    private final LeaguePermissionContext permissionContext;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameLifecycleService gameLifecycleService;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameEventPublisher gameEventPublisher;
    private final OwnerArchiveGate ownerArchiveGate;

    @Autowired
    GameResultServiceImpl(
            GameRepository gameRepository,
            GameResultRepository gameResultRepository,
            TeamInstanceRepository teamInstanceRepository,
            LeagueRepository leagueRepository,
            GameScoreService gameScoreService,
            LeaguePermissionContext permissionContext,
            LeagueTeamRepository leagueTeamRepository,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher,
            LeagueGameReadGate leagueGameReadGate,
            GameLifecycleService gameLifecycleService,
            GameResultAuditRepository gameResultAuditRepository,
            GameEventPublisher gameEventPublisher,
            OwnerArchiveGate ownerArchiveGate) {
        this.gameRepository = gameRepository;
        this.gameResultRepository = gameResultRepository;
        this.teamInstanceRepository = teamInstanceRepository;
        this.leagueRepository = leagueRepository;
        this.gameScoreService = gameScoreService;
        this.permissionContext = permissionContext;
        this.leagueTeamRepository = leagueTeamRepository;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameLifecycleService = gameLifecycleService;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameEventPublisher = gameEventPublisher;
        this.ownerArchiveGate = ownerArchiveGate;
    }

    @Override
    @Transactional
    public GameResult report(Long gameId, Map<Long, Integer> totalsByTeamInstanceId, PlaygroundPrincipal principal) {
        requireReporterBeforeTheLock(gameId, principal);
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(GameNotFoundException::new);
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.REPORT,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }
        GameResult result = requireReportable(game);
        if (totalsByTeamInstanceId != null) {
            Set<Long> teamInstanceIds =
                    teamInstances.stream().map(TeamInstance::getId).collect(Collectors.toSet());
            if (!totalsByTeamInstanceId.keySet().equals(teamInstanceIds)) {
                throw new InvalidRequestException();
            }
            gameScoreService.saveTotals(game, totalsByTeamInstanceId);
        }
        requireScore(gameId);

        result.setReportedById(principal.id());
        result.setReportedByTeamIds(sourceTeamIdsOfUser(principal.id(), teamInstances));
        result.setReportedAt(Instant.now());
        result.setConfirmedById(null);
        result.setConfirmedAt(null);
        GameResult saved = gameResultRepository.save(result);

        eventPublisher.publishEvent(new GameResultReportedEvent(gameId, saved.getId(), league.getId(), principal.id()));
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Reported result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    private void requireReporterBeforeTheLock(Long gameId, PlaygroundPrincipal principal) {
        LeagueAuthRow league = gameRepository
                .findLeagueIdById(gameId)
                .flatMap(leagueRepository::findAuthRowById)
                .orElseThrow(GameNotFoundException::new);
        try {
            assertGameResultAllowed(
                    principal,
                    permissionContext.gameResultResource(
                            gameId,
                            league.getId(),
                            league.getOrganizationId(),
                            league.getVisibility(),
                            teamInstanceRepository.findSourceTeamIdsByGameId(gameId)),
                    league.getId(),
                    PlaygroundResourceAction.REPORT,
                    CAPTAIN_OR_ADMIN);
        } catch (InsufficientLeagueRoleException e) {
            leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
            throw e;
        }
    }

    @Override
    @Transactional
    public ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal) {
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(GameNotFoundException::new);
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        GameResult result = gameResultRepository.findWithLockById(gameId).orElse(null);
        requireConfirmer(principal, gameId, league, teamInstances, result);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }
        if (result == null) {
            throw new GameResultNotReportedException(gameId);
        }
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.isReportableStatus(game.getGameStatus())) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        requireScore(gameId);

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

    private void requireConfirmer(
            PlaygroundPrincipal principal,
            Long gameId,
            League league,
            List<TeamInstance> teamInstances,
            GameResult resultOrNull) {
        try {
            assertGameResultAllowed(
                    principal,
                    permissionContext.gameResultResource(gameId, league, sourceTeamIds(teamInstances), resultOrNull),
                    league.getId(),
                    PlaygroundResourceAction.CONFIRM,
                    CAPTAIN_OR_ADMIN);
        } catch (InsufficientLeagueRoleException e) {
            if (resultOrNull != null && principal.id().equals(resultOrNull.getReportedById())) {
                throw new SelfConfirmBlockedException(gameId, principal.id());
            }
            throw e;
        }
    }

    @Override
    @Transactional
    public Game dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(GameNotFoundException::new);
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.DISPUTE,
                CAPTAIN_OR_ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        rateLimiter.tryConsumeOrThrow("disputeGameResult:" + gameId + ":" + principal.id(), 1);

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        if (game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(gameId);
        }
        if (!GameResultStateRules.canDispute(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = winnerOf(gameId);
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
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Disputed result for game {} by user {}", gameId, principal.id());
        return game;
    }

    @Override
    @Transactional
    public Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal) {
        GameLeagueLock leagueLock = ownerArchiveGate.lockLeagueOfGame(gameId);
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(GameNotFoundException::new);
        leagueLock.requireLockedFor(game);
        leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
        League league = requireLeague(game.getLeagueId());
        List<TeamInstance> teamInstances = teamInstanceRepository.findByGame_IdIn(List.of(gameId));
        assertGameResultAllowed(
                principal,
                gameResultResource(gameId, league, teamInstances),
                league.getId(),
                PlaygroundResourceAction.VOID,
                ADMIN);
        if (leagueLock.archived()) {
            throw new LeagueArchivedException(league.getId());
        }

        GameResult result = gameResultRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new GameResultNotReportedException(gameId));
        if (result.getConfirmedAt() == null) {
            throw new GameResultNotConfirmedException(gameId);
        }
        if (!GameResultStateRules.canVoid(game.getGameStatus(), result)) {
            throw new GameNotReportableException(gameId, game.getGameStatus());
        }

        Long winnerTeamInstanceId = winnerOf(gameId);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.VOID,
                principal.id(),
                reason,
                winnerTeamInstanceId,
                GameResultAudit.snapshotOf(result, winnerTeamInstanceId)));
        gameResultRepository.delete(result);
        gameResultRepository.flush();
        Game unfinalized = gameLifecycleService.unfinalizeForVoidedResult(gameId, principal.id());

        eventPublisher.publishEvent(new GameResultVoidedEvent(
                gameId, league.getId(), principal.id(), reason, winnerTeamInstanceId, sourceTeamIds(teamInstances)));
        log.debug("Voided result for game {} by user {}", gameId, principal.id());
        return unfinalized;
    }

    private void requireScore(Long gameId) {
        if (gameScoreService.resultsOf(List.of(gameId)).get(gameId) instanceof NotEntered) {
            throw new ScoreNotEnteredException();
        }
    }

    private Long winnerOf(Long gameId) {
        GameScoreResult result = gameScoreService.resultsOf(List.of(gameId)).get(gameId);
        return result instanceof Winner(Long teamInstanceId) ? teamInstanceId : null;
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private GameResult requireReportable(Game game) {
        GameStatus status = game.getGameStatus();
        if (status == GameStatus.CANCELLED || status == GameStatus.FORFEITED) {
            throw new GameNotReportableException(game.getId(), status);
        }
        GameResult result =
                gameResultRepository.findWithLockById(game.getId()).orElseGet(() -> newResult(game.getId()));
        if (result.getConfirmedAt() != null) {
            throw new GameResultAlreadyConfirmedException(game.getId());
        }
        if (!GameResultStateRules.isReportableStatus(status)) {
            throw new GameNotReportableException(game.getId(), status);
        }
        return result;
    }

    private static GameResult newResult(Long gameId) {
        GameResult result = new GameResult();
        result.setId(gameId);
        return result;
    }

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

    private PermissionResource gameResultResource(Long gameId, League league, List<TeamInstance> teamInstances) {
        return permissionContext.gameResultResource(gameId, league, sourceTeamIds(teamInstances));
    }

    private Set<Long> sourceTeamIdsOfUser(Long userId, List<TeamInstance> teamInstances) {
        List<TeamInstance> playedFor = teamInstances.stream()
                .filter(teamInstance -> teamInstance.getRoster().stream()
                        .anyMatch(player -> player.getId().equals(userId)))
                .toList();
        Set<Long> teamIds = new HashSet<>(sourceTeamIds(playedFor));
        teamIds.addAll(leagueTeamRepository.findIdsWhereCaptainOrPlayer(sourceTeamIds(teamInstances), userId));
        return teamIds;
    }

    private static List<Long> sourceTeamIds(List<TeamInstance> teamInstances) {
        return teamInstances.stream()
                .map(TeamInstance::getSourceTeamId)
                .filter(Objects::nonNull)
                .toList();
    }
}
