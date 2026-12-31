package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidRequestException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.domain.GameSide;
import com.wilton.playground.core.domain.score.GameScoreResult;
import com.wilton.playground.core.domain.score.GameScoreResult.NotEntered;
import com.wilton.playground.core.domain.score.GameScoreResult.Winner;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import com.wilton.playground.core.repository.GameSideRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameScoreService;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.league.competition.domain.GameResultAudit;
import com.wilton.playground.league.competition.domain.GameResultAuditAction;
import com.wilton.playground.league.competition.event.GameResultConfirmedEvent;
import com.wilton.playground.league.competition.event.GameResultDisputedEvent;
import com.wilton.playground.league.competition.event.GameResultReportedEvent;
import com.wilton.playground.league.competition.event.GameResultVoidedEvent;
import com.wilton.playground.league.competition.repository.GameResultAuditRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.service.GameResultService;
import com.wilton.playground.league.competition.service.dto.ConfirmedGameResult;
import com.wilton.playground.league.exception.GameNotReportableException;
import com.wilton.playground.league.exception.GameResultAlreadyConfirmedException;
import com.wilton.playground.league.exception.GameResultNotConfirmedException;
import com.wilton.playground.league.exception.GameResultNotReportedException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.ScoreNotEnteredException;
import com.wilton.playground.league.exception.SelfConfirmBlockedException;
import com.wilton.playground.league.shared.security.LeagueRateLimiter;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    private static final String PLAYER_OR_ADMIN = "LEAGUE_PLAYER_OR_ADMIN";
    private static final String CAPTAIN_OR_ADMIN = "LEAGUE_CAPTAIN_OR_ADMIN";
    private static final String ADMIN = "LEAGUE_ADMIN";

    private final GameRepository gameRepository;
    private final GameResultRepository gameResultRepository;
    private final GameSideRepository gameSideRepository;
    private final GameScoreService gameScoreService;
    private final GameActions gameActions;
    private final LeagueGameActs leagueGameActs;
    private final LeagueTeamPlayerRepository teamPlayerRepository;
    private final LeagueRateLimiter rateLimiter;
    private final ApplicationEventPublisher eventPublisher;
    private final LeagueGameReadGate leagueGameReadGate;
    private final GameLifecycleService gameLifecycleService;
    private final GameResultAuditRepository gameResultAuditRepository;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameResultServiceImpl(
            GameRepository gameRepository,
            GameResultRepository gameResultRepository,
            GameSideRepository gameSideRepository,
            GameScoreService gameScoreService,
            GameActions gameActions,
            LeagueGameActs leagueGameActs,
            LeagueTeamPlayerRepository teamPlayerRepository,
            LeagueRateLimiter rateLimiter,
            ApplicationEventPublisher eventPublisher,
            LeagueGameReadGate leagueGameReadGate,
            GameLifecycleService gameLifecycleService,
            GameResultAuditRepository gameResultAuditRepository,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameResultRepository = gameResultRepository;
        this.gameSideRepository = gameSideRepository;
        this.gameScoreService = gameScoreService;
        this.gameActions = gameActions;
        this.leagueGameActs = leagueGameActs;
        this.teamPlayerRepository = teamPlayerRepository;
        this.rateLimiter = rateLimiter;
        this.eventPublisher = eventPublisher;
        this.leagueGameReadGate = leagueGameReadGate;
        this.gameLifecycleService = gameLifecycleService;
        this.gameResultAuditRepository = gameResultAuditRepository;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public GameResult report(Long gameId, Map<Long, Integer> totalsBySideId, PlaygroundPrincipal principal) {
        requireReporterBeforeTheLock(gameId, principal);
        LockedGame locked = leagueGameActs.lockForWrite(gameId, principal);
        Game game = locked.game();
        leagueGameActs.require(
                GameAction.REPORT_RESULT, locked, principal, PLAYER_OR_ADMIN, () -> whyItTakesNoReport(game));
        GameResult result = lockedResult(gameId).orElseGet(() -> newResult(gameId));
        List<GameSide> sides = gameSideRepository.findByGame_IdIn(List.of(gameId));
        if (totalsBySideId != null) {
            Set<Long> sideIds = sides.stream().map(GameSide::getId).collect(Collectors.toSet());
            if (!totalsBySideId.keySet().equals(sideIds)) {
                throw new InvalidRequestException();
            }
            gameScoreService.saveTotals(game, totalsBySideId);
        }
        requireScore(gameId);

        result.setReportedById(principal.id());
        result.setReportedByTeamIds(leagueTeamIdsOfUser(principal.id(), gameId, sides));
        result.setReportedAt(Instant.now());
        result.setConfirmedById(null);
        result.setConfirmedAt(null);
        GameResult saved = gameResultRepository.save(result);

        eventPublisher.publishEvent(
                new GameResultReportedEvent(gameId, saved.getId(), game.getLeagueId(), principal.id()));
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Reported result for game {} by user {}", gameId, principal.id());
        return saved;
    }

    private void requireReporterBeforeTheLock(Long gameId, PlaygroundPrincipal principal) {
        try {
            gameActions.requireReporterBeforeTheLock(gameId, principal);
        } catch (AccessDeniedException e) {
            leagueGameReadGate.requireReadableLeagueGame(gameId, principal);
            Long leagueId = gameRepository.findLeagueIdById(gameId).orElseThrow(GameNotFoundException::new);
            throw new InsufficientLeagueRoleException(leagueId, PLAYER_OR_ADMIN);
        }
    }

    @Override
    @Transactional
    public ConfirmedGameResult confirm(Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = leagueGameActs.lockForWrite(gameId, principal);
        Game game = locked.game();
        requireConfirmer(locked, principal);
        GameResult result = resultOf(gameId);
        requireScore(gameId);

        Instant now = Instant.now();
        result.setConfirmedById(principal.id());
        result.setConfirmedAt(now);
        GameResult saved = gameResultRepository.save(result);
        Game finalized = gameLifecycleService.finalizeForConfirmedResult(gameId);

        eventPublisher.publishEvent(
                new GameResultConfirmedEvent(gameId, saved.getId(), game.getLeagueId(), principal.id()));
        log.debug("Confirmed result for game {} by user {}", gameId, principal.id());
        return new ConfirmedGameResult(saved, finalized);
    }

    private void requireConfirmer(LockedGame locked, PlaygroundPrincipal principal) {
        Game game = locked.game();
        try {
            leagueGameActs.require(
                    GameAction.CONFIRM_RESULT, locked, principal, CAPTAIN_OR_ADMIN, () -> whyNothingWaits(game));
        } catch (InsufficientLeagueRoleException e) {
            boolean isTheReporter = lockedResult(game.getId())
                    .filter(result -> principal.id().equals(result.getReportedById()))
                    .isPresent();
            if (isTheReporter) {
                throw new SelfConfirmBlockedException(game.getId(), principal.id());
            }
            throw e;
        }
    }

    @Override
    @Transactional
    public Game dispute(Long gameId, String note, PlaygroundPrincipal principal) {
        LockedGame locked = leagueGameActs.lockForWrite(gameId, principal);
        Game game = locked.game();
        leagueGameActs.require(
                GameAction.DISPUTE_RESULT, locked, principal, CAPTAIN_OR_ADMIN, () -> whyNothingWaits(game));

        rateLimiter.tryConsumeOrThrow("disputeGameResult:" + gameId + ":" + principal.id(), 1);

        GameResult result = resultOf(gameId);
        Long winnerSideId = winnerOf(gameId);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.DISPUTE,
                principal.id(),
                note,
                winnerSideId,
                GameResultAudit.snapshotOf(result, winnerSideId)));
        Long reportedById = result.getReportedById();
        gameResultRepository.delete(result);

        eventPublisher.publishEvent(
                new GameResultDisputedEvent(gameId, game.getLeagueId(), principal.id(), reportedById, note));
        gameEventPublisher.pushGameChanged(gameId);
        log.debug("Disputed result for game {} by user {}", gameId, principal.id());
        return game;
    }

    @Override
    @Transactional
    public Game voidResult(Long gameId, String reason, PlaygroundPrincipal principal) {
        LockedGame locked = leagueGameActs.lockForWrite(gameId, principal);
        Game game = locked.game();
        leagueGameActs.require(
                GameAction.REOPEN_RESULT, locked, principal, ADMIN, () -> whyThereIsNothingToReopen(game));

        List<Long> leagueTeamIds = gameSideRepository.findLeagueTeamIdsByGameId(gameId);
        GameResult result = resultOf(gameId);
        Long winnerSideId = winnerOf(gameId);
        gameResultAuditRepository.save(GameResultAudit.of(
                gameId,
                GameResultAuditAction.VOID,
                principal.id(),
                reason,
                winnerSideId,
                GameResultAudit.snapshotOf(result, winnerSideId)));
        gameResultRepository.delete(result);
        gameResultRepository.flush();
        Game unfinalized = gameLifecycleService.unfinalizeForVoidedResult(gameId, principal.id());

        eventPublisher.publishEvent(new GameResultVoidedEvent(
                gameId, game.getLeagueId(), principal.id(), reason, winnerSideId, leagueTeamIds));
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
        return result instanceof Winner(Long sideId) ? sideId : null;
    }

    private Optional<GameResult> lockedResult(Long gameId) {
        return gameResultRepository.findWithLockById(gameId);
    }

    private GameResult resultOf(Long gameId) {
        return lockedResult(gameId).orElseThrow(() -> new GameResultNotReportedException(gameId));
    }

    private RuntimeException whyItTakesNoReport(Game game) {
        boolean calledOff =
                game.getGameStatus() == GameStatus.CANCELLED || game.getGameStatus() == GameStatus.FORFEITED;
        boolean isConfirmed = lockedResult(game.getId())
                .filter(result -> result.getConfirmedAt() != null)
                .isPresent();
        return isConfirmed && !calledOff
                ? new GameResultAlreadyConfirmedException(game.getId())
                : new GameNotReportableException(game.getId(), game.getGameStatus());
    }

    private RuntimeException whyNothingWaits(Game game) {
        resultOf(game.getId());
        return whyItTakesNoReport(game);
    }

    private RuntimeException whyThereIsNothingToReopen(Game game) {
        return resultOf(game.getId()).getConfirmedAt() == null
                ? new GameResultNotConfirmedException(game.getId())
                : new GameNotReportableException(game.getId(), game.getGameStatus());
    }

    private static GameResult newResult(Long gameId) {
        GameResult result = new GameResult();
        result.setId(gameId);
        return result;
    }

    private Set<Long> leagueTeamIdsOfUser(Long userId, Long gameId, List<GameSide> sides) {
        Set<Long> teamIds = new HashSet<>(gameSideRepository.findLeagueTeamIdsByGameIdAndUserId(gameId, userId));
        teamIds.addAll(teamPlayerRepository.findTeamIdsWherePlayer(leagueTeamIds(sides), userId));
        return teamIds;
    }

    private static List<Long> leagueTeamIds(List<GameSide> sides) {
        return sides.stream()
                .map(GameSide::getLeagueTeamId)
                .filter(Objects::nonNull)
                .toList();
    }
}
