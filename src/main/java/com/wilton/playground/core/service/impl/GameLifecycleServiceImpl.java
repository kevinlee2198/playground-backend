package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.core.GameStateConstants.GameEvent;
import com.wilton.playground.common.core.GameStateConstants.GameState;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.dto.GameFinishedEvent;
import com.wilton.playground.core.service.dto.GameStartedEvent;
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
    private final GameRepository gameRepository;
    private final ApplicationEventPublisher publisher; // todo - switch the an external queue
    private final PermissionService permissionService;

    @Autowired
    public GameLifecycleServiceImpl(
            GameRepository gameRepository, ApplicationEventPublisher publisher, PermissionService permissionService) {
        this.gameRepository = gameRepository;
        this.publisher = publisher;
        this.permissionService = permissionService;
    }

    @Override
    @Transactional
    public Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, game, PlaygroundResourceAction.START);

        GameState nextState = game.getGameState().next(GameEvent.START);
        game.setGameState(nextState);
        game.setStartDate(eventTime);

        game = gameRepository.save(game);

        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                // This runs AFTER the transaction is successfully written to disk
                publisher.publishEvent(new GameStartedEvent(id));
            }
        });

        return game;
    }

    @Override
    @Transactional
    public Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = gameRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        canUserPerformActionStrict(
                permissionService, principal, GAME_RESOURCE_NAME, game, PlaygroundResourceAction.END);

        GameState nextState = game.getGameState().next(GameEvent.FINISH);
        game.setGameState(nextState);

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
                publisher.publishEvent(new GameFinishedEvent(id));
            }
        });

        return game;
    }
}
