package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.repository.GameResultRepository;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameResultWriter {

    private final GameRepository gameRepository;
    private final GameResultRepository gameResultRepository;

    @Autowired
    GameResultWriter(GameRepository gameRepository, GameResultRepository gameResultRepository) {
        this.gameRepository = gameRepository;
        this.gameResultRepository = gameResultRepository;
    }

    GameResult lockedOrNew(Long gameId) {
        return gameResultRepository.findWithLockById(gameId).orElseGet(() -> new GameResult(gameId));
    }

    Game settle(Game game, GameResult result, Long confirmedById) {
        result.confirm(confirmedById, Instant.now());
        return over(game, result);
    }

    Game over(Game game, GameResult result) {
        if (game.getStartedAt() != null && game.getEndedAt() == null) {
            game.setEndedAt(Collections.max(List.of(game.getStartedAt(), Instant.now())));
        }
        return save(game, result, GameStatus.COMPLETE);
    }

    void overIfScheduled(Game game, GameResult result) {
        if (game.getGameStatus() == GameStatus.SCHEDULED) {
            over(game, result);
        } else {
            save(result);
        }
    }

    Game back(Game game, GameResult result) {
        boolean isOver = game.getEndedAt() != null || game.isRecorded();
        return save(game, result, isOver ? GameStatus.COMPLETE : GameStatus.SCHEDULED);
    }

    private void save(GameResult result) {
        if (!result.saysNothing()) {
            gameResultRepository.save(result);
        } else if (!result.isNew()) {
            gameResultRepository.delete(result);
        }
    }

    private Game save(Game game, GameResult result, GameStatus status) {
        game.setGameStatus(status);
        save(result);
        return gameRepository.save(game);
    }
}
