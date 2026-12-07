package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformAction;
import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.GameNotFoundException;
import com.wilton.playground.common.exception.InvalidGameStatusTransitionException;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnricher;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.exception.InsufficientGameRoleException;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameFinalizationHook;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.GameWriteGate.GameParentLock;
import com.wilton.playground.core.service.GameWriteKind;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameLifecycleServiceImpl implements GameLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(GameLifecycleServiceImpl.class);

    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GamePermissionPrincipals gamePermissionPrincipals;
    private final GameService gameService;
    private final List<GameFinalizationHook> finalizationHooks;
    private final GameWriteGate gameWriteGate;

    @Autowired
    public GameLifecycleServiceImpl(
            GameRepository gameRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GamePermissionPrincipals gamePermissionPrincipals,
            GameService gameService,
            List<GameFinalizationHook> finalizationHooks,
            GameWriteGate gameWriteGate) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
        this.gameService = gameService;
        this.finalizationHooks = finalizationHooks;
        this.gameWriteGate = gameWriteGate;
    }

    @Override
    @Transactional
    public Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(id));
        Game game = gameRepository
                .findWithLockById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        parentLock.requireCovers(game);
        assertCanPerform(game, principal, PlaygroundResourceAction.START);
        parentLock.requireWritable(game.getId(), GameWriteKind.START);

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.START);
        game.setGameStatus(nextState);
        game.setStartDate(eventTime);

        game = gameRepository.save(game);

        gameEventPublisher.publishAfterCommit(new GameStartedEvent(id, eventTime));

        log.info("Game {} started", game.getId());
        return game;
    }

    @Override
    @Transactional
    public Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(id));
        Game game = gameRepository
                .findWithLockById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        parentLock.requireCovers(game);
        assertCanPerform(game, principal, PlaygroundResourceAction.END);
        parentLock.requireWritable(game.getId(), GameWriteKind.END);

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.FINISH);
        game.setGameStatus(nextState);

        if (eventTime.isBefore(game.getStartDate())) {
            throw new IllegalArgumentException(
                    String.format("End date %s cannot be before start date %s", eventTime, game.getStartDate()));
        }

        game.setEndDate(eventTime);

        game = gameRepository.save(game);

        gameEventPublisher.publishAfterCommit(new GameEndedEvent(id, eventTime));

        log.info("Game {} ended", game.getId());
        return game;
    }

    @Override
    @Transactional
    public Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        parentLock.requireCovers(game);
        assertCanPerform(game, principal, PlaygroundResourceAction.UPDATE);
        parentLock.requireWritable(game.getId(), GameWriteKind.FINALIZE);
        if (game.isRecorded()) {
            throw new InvalidGameStatusTransitionException(game.getGameStatus());
        }
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.FINALIZE));
        Game saved = gameRepository.save(game);
        gameEventPublisher.publishAfterCommit(new GameResultsFinalizedEvent(gameId, Instant.now()));
        log.info("Game {} results finalized", saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        parentLock.requireCovers(game);
        assertCanPerform(game, principal, PlaygroundResourceAction.UPDATE);
        parentLock.requireWritable(game.getId(), GameWriteKind.UNFINALIZE);
        return unfinalize(game, principal.id());
    }

    @Override
    @Transactional
    public Game finalizeForConfirmedResult(Long gameId) {
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CONFIRM_RESULT));
        Game saved = gameRepository.save(game);
        gameEventPublisher.publishAfterCommit(new GameResultsFinalizedEvent(gameId, Instant.now()));
        log.info("Game {} results finalized by confirmed result", saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public Game unfinalizeForVoidedResult(Long gameId, Long actorId) {
        Game game = gameRepository
                .findWithLockById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        return unfinalize(game, actorId);
    }

    private Game unfinalize(Game game, Long actorId) {
        Long gameId = game.getId();
        finalizationHooks.forEach(hook -> hook.beforeUnfinalize(gameId, actorId));
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.UNFINALIZE));
        Game saved = gameRepository.save(game);
        gameEventPublisher.publishAfterCommit(new GameResultsUnfinalizedEvent(gameId, Instant.now()));
        log.info("Game {} results unfinalized", saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public Game cancelGame(Long gameId, String reason, PlaygroundPrincipal principal) {
        GameParentLock parentLock = gameWriteGate.lockParentsOf(List.of(gameId));
        Game game = gameRepository.findWithLockById(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        parentLock.requireCovers(game);
        if (!gameService.isReadable(game, principal)) {
            logDenied(principal, gameId, PlaygroundResourceAction.READ, "NOT_FOUND");
            throw new GameNotFoundException(gameId);
        }
        if (!canUserPerformAction(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.CANCEL,
                managerEnricher(game))) {
            logDenied(principal, gameId, PlaygroundResourceAction.CANCEL, "DENIED");
            throw new InsufficientGameRoleException(gameId);
        }
        parentLock.requireWritable(game.getId(), GameWriteKind.CANCEL);

        Game saved = applyCancel(game);
        gameEventPublisher.publishAfterCommit(new GameCancelledEvent(
                gameId, game.getLeagueId(), game.getGroupId(), principal.id(), reason, Instant.now()));
        log.info("Game {} cancelled", gameId);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt, Long actorId) {
        if (gameIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Game game : gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)) {
            if (game.getGameStatus() != GameStatus.SCHEDULED
                    || !game.getStartDate().isAfter(archivedAt)) {
                continue;
            }
            applyCancel(game);
            gameEventPublisher.pushAfterCommit(new GameCancelledEvent(
                    game.getId(), game.getLeagueId(), game.getGroupId(), actorId, null, archivedAt));
            ids.add(game.getId());
        }
        log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", ids.size());
        return ids;
    }

    private Game applyCancel(Game game) {
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CANCEL));
        return gameRepository.save(game);
    }

    private void assertCanPerform(Game game, PlaygroundPrincipal principal, PlaygroundResourceAction action) {
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                action,
                managerEnricher(game));
    }

    private ResourceAttributeEnricher managerEnricher(Game game) {
        var ownership = gameOwnershipResolver.resolve(game.getId());
        return ResourceAttributeEnrichers.withGameScope(
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                game.getGroupId(),
                game.getLeagueId());
    }

    private static void logDenied(
            PlaygroundPrincipal principal, Long gameId, PlaygroundResourceAction action, String outcome) {
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                GAME_RESOURCE_NAME,
                gameId,
                action,
                outcome);
    }
}
