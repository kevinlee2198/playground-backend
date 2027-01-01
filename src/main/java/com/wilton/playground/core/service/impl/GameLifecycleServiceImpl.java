package com.wilton.playground.core.service.impl;

import static com.wilton.playground.core.security.GameVisibilityAttributeMaps.GAME_RESOURCE_NAME;

import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameAction;
import com.wilton.playground.core.service.GameActions;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.core.service.GameQuestion;
import com.wilton.playground.core.service.GameWriteGate;
import com.wilton.playground.core.service.LockedGame;
import com.wilton.playground.core.service.dto.event.GameCancelledEvent;
import com.wilton.playground.core.service.dto.event.GameStartedEvent;
import java.time.Instant;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class GameLifecycleServiceImpl implements GameLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(GameLifecycleServiceImpl.class);

    private final GameRepository gameRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final GameEventPublisher gameEventPublisher;
    private final GameResultWriter gameResultWriter;
    private final GameWriteGate gameWriteGate;
    private final GameActions gameActions;
    private final GameCommands gameCommands;

    @Autowired
    GameLifecycleServiceImpl(
            GameRepository gameRepository,
            ApplicationEventPublisher applicationEventPublisher,
            GameEventPublisher gameEventPublisher,
            GameResultWriter gameResultWriter,
            GameWriteGate gameWriteGate,
            GameActions gameActions,
            GameCommands gameCommands) {
        this.gameRepository = gameRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        this.gameEventPublisher = gameEventPublisher;
        this.gameResultWriter = gameResultWriter;
        this.gameWriteGate = gameWriteGate;
        this.gameActions = gameActions;
        this.gameCommands = gameCommands;
    }

    @Override
    @Transactional
    public Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = lockGameFor(GameAction.START, id, principal);
        requireNotInTheFuture(eventTime);

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.START);
        game.setGameStatus(nextState);
        game.setStartedAt(eventTime);

        game = gameRepository.save(game);

        applicationEventPublisher.publishEvent(new GameStartedEvent(id));
        gameEventPublisher.pushGameChanged(id);

        log.info("Game {} started", game.getId());
        return game;
    }

    @Override
    @Transactional
    public Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal) {
        Game game = lockGameFor(GameAction.END, id, principal);
        requireNotInTheFuture(eventTime);

        GameStatus nextState = game.getGameStatus().next(GameLifecycleEvent.FINISH);
        game.setGameStatus(nextState);

        if (eventTime.isBefore(game.getStartedAt())) {
            throw new WrongStateException();
        }

        game.setEndedAt(eventTime);

        game = gameRepository.save(game);

        gameEventPublisher.pushGameChanged(id);

        log.info("Game {} ended", game.getId());
        return game;
    }

    @Override
    @Transactional
    public Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        Game game = lockGameFor(GameAction.FINALIZE_RESULTS, gameId, principal);

        Game saved = gameResultWriter.settle(game, gameResultWriter.lockedOrNew(gameId), principal.id());
        gameEventPublisher.pushGameChanged(gameId);
        log.info("Game {} results finalized", saved.getId());
        return saved;
    }

    @Override
    @Transactional
    public Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal) {
        Game game = lockGameFor(GameAction.UNFINALIZE_RESULTS, gameId, principal);

        GameResult result = gameResultWriter.lockedOrNew(gameId);
        result.clearConfirmation();
        Game saved = gameResultWriter.over(game, result);
        gameEventPublisher.pushGameChanged(gameId);
        log.info("Game {} results unfinalized", saved.getId());
        return saved;
    }

    private static void requireNotInTheFuture(Instant moment) {
        if (moment.isAfter(Instant.now().plus(GameStartResolver.CLOCK_SKEW_ALLOWANCE))) {
            throw new WrongStateException();
        }
    }

    private Game lockGameFor(GameAction action, Long gameId, PlaygroundPrincipal principal) {
        return lockFor(action, gameId, principal).game();
    }

    private LockedGame lockFor(GameAction action, Long gameId, PlaygroundPrincipal principal) {
        LockedGame locked = lock(gameId);
        gameActions.require(Set.of(GameQuestion.ofGame(gameId, action)), locked, principal);
        return locked;
    }

    private LockedGame lock(Long gameId) {
        return gameWriteGate
                .lockForWrite(gameId)
                .orElseThrow(() -> new ResourceNotFoundException(GAME_RESOURCE_NAME, "id", gameId));
    }

    @Override
    @Transactional
    public Game cancelGame(Long gameId, String note, PlaygroundPrincipal principal) {
        LockedGame locked = lock(gameId);
        Game game = locked.game();
        boolean isPossible = gameActions.requirePermissionAndAskIfPossible(
                GameQuestion.ofGame(gameId, GameAction.CANCEL), locked, principal);
        if (!isPossible) {
            if (game.getGameStatus() == GameStatus.CANCELLED) {
                return game;
            }
            throw new WrongStateException();
        }

        game.cancel(note);
        Game saved = gameRepository.save(game);
        applicationEventPublisher.publishEvent(new GameCancelledEvent(gameId, principal.id()));
        gameEventPublisher.pushGameChanged(gameId);
        log.info("Game {} cancelled", gameId);
        return saved;
    }

    @Override
    @Transactional
    public Game resumeGame(Long gameId, PlaygroundPrincipal principal) {
        return gameCommands.resume(lockFor(GameAction.RESUME, gameId, principal), principal.id());
    }
}
