package com.wilton.playground.core.service.impl;

import static com.wilton.playground.common.security.SecurityUtil.canUserPerformActionStrict;
import static com.wilton.playground.core.service.impl.GameServiceImpl.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.ResourceAttributeEnrichers;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.security.GamePermissionPrincipals;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameOwnershipResolver;
import com.wilton.playground.core.service.dto.event.GameEndedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsFinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameResultsUnfinalizedEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameLifecycleServiceImpl implements GameLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(GameLifecycleServiceImpl.class);

    private final GameRepository gameRepository;
    private final PermissionService permissionService;
    private final GameOwnershipResolver gameOwnershipResolver;
    private final GameEventPublisher gameEventPublisher;
    private final GamePermissionPrincipals gamePermissionPrincipals;

    @Autowired
    public GameLifecycleServiceImpl(
            GameRepository gameRepository,
            PermissionService permissionService,
            GameOwnershipResolver gameOwnershipResolver,
            GameEventPublisher gameEventPublisher,
            GamePermissionPrincipals gamePermissionPrincipals) {
        this.gameRepository = gameRepository;
        this.permissionService = permissionService;
        this.gameOwnershipResolver = gameOwnershipResolver;
        this.gameEventPublisher = gameEventPublisher;
        this.gamePermissionPrincipals = gamePermissionPrincipals;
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
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.START,
                ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                        game.getGroupId()));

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
        Game game = gameRepository
                .findById(id)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", id));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.END,
                ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                        game.getGroupId()));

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
        Game game = gameRepository
                .findById(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
        var ownership = gameOwnershipResolver.resolve(game.getId());
        canUserPerformActionStrict(
                permissionService,
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                        game.getGroupId()));
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.FINALIZE));
        Game saved = gameRepository.save(game);
        gameEventPublisher.publishAfterCommit(new GameResultsFinalizedEvent(gameId, Instant.now()));
        log.info("Game {} results finalized", saved.getId());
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
                gamePermissionPrincipals.build(principal),
                GAME_RESOURCE_NAME,
                game,
                PlaygroundResourceAction.UPDATE,
                ResourceAttributeEnrichers.withGameGroup(
                        ResourceAttributeEnrichers.gameOwnership(ownership.ownerId(), ownership.editorIds()),
                        game.getGroupId()));
        game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.UNFINALIZE));
        Game saved = gameRepository.save(game);
        gameEventPublisher.publishAfterCommit(new GameResultsUnfinalizedEvent(gameId, Instant.now()));
        log.info("Game {} results unfinalized", saved.getId());
        return saved;
    }
}
