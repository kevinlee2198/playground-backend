package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.core.GameLifecycleEvent;
import com.wilton.playground.common.core.GameStatus;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.listener.dto.GameFinishedApplicationEvent;
import com.wilton.playground.core.listener.dto.GameStartedApplicationEvent;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import com.wilton.playground.core.service.dto.event.GameSubscriptionEvent;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class GameLifecycleServiceImpl implements GameLifecycleService {

    private static void publishAfterCommit(GameEventPublisher publisher, GameSubscriptionEvent event) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                publisher.publish(event);
            }
        });
    }

    private final GameRepository gameRepository;
    private final ApplicationEventPublisher publisher; // todo - switch the an external queue
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    public GameLifecycleServiceImpl(
            GameRepository gameRepository,
            ApplicationEventPublisher publisher,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.publisher = publisher;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional
    public Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.START,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.START);
        game.setGameStatus(nextState);
        game.setStartDate(eventTime);

        game = gameRepository.save(game);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // This runs AFTER the transaction is successfully written to disk
                publisher.publishEvent(new GameStartedApplicationEvent(id));
            }
        });
        publishAfterCommit(gameEventPublisher, new GameStartedEvent(id, eventTime));

        return game;
    }

    @Override
    @Transactional
    public Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.END,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.FINISH);
        game.setGameStatus(nextState);

        if (eventTime.isBefore(game.getStartDate())) {
            throw new IllegalArgumentException(
                    String.format("End date %s cannot be before start date %s", eventTime, game.getStartDate()));
        }

        game.setEndDate(eventTime);

        game = gameRepository.save(game);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // This runs AFTER the transaction is successfully written to disk
                publisher.publishEvent(new GameFinishedApplicationEvent(id));
            }
        });
        publishAfterCommit(gameEventPublisher, new GameEndedEvent(id, eventTime));

        return game;
    }

    @Override
    @Transactional
    public Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
        game.setResultsFinalized(true);
        Game saved = gameRepository.save(game);
        publishAfterCommit(gameEventPublisher, new GameResultsFinalizedEvent(gameId, Instant.now()));
        return saved;
    }

    @Override
    @Transactional
    public Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                principal,
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()));
        game.setResultsFinalized(false);
        Game saved = gameRepository.save(game);
        publishAfterCommit(gameEventPublisher, new GameResultsUnfinalizedEvent(gameId, Instant.now()));
        return saved;
    }
}
