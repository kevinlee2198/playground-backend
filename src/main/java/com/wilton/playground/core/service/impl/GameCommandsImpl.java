package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.shared.GameLifecycleEvent;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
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
class GameCommandsImpl implements GameCommands {

    private static final Logger log = LoggerFactory.getLogger(GameCommandsImpl.class);

    private final GameRepository gameRepository;
    private final GameEventPublisher gameEventPublisher;

    @Autowired
    GameCommandsImpl(GameRepository gameRepository, GameEventPublisher gameEventPublisher) {
        this.gameRepository = gameRepository;
        this.gameEventPublisher = gameEventPublisher;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> cancelForOwnerArchive(Collection<Long> gameIds, Instant archivedAt) {
        if (gameIds.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Game game : gameRepository.findWithLockByIdInOrderByIdAsc(gameIds)) {
            if (game.getGameStatus() != GameStatus.SCHEDULED
                    || !game.getStartDate().isAfter(archivedAt)) {
                continue;
            }
            game.setGameStatus(game.getGameStatus().next(GameLifecycleEvent.CANCEL));
            gameRepository.save(game);
            gameEventPublisher.pushGameChanged(game.getId());
            ids.add(game.getId());
        }
        log.info("Cancelling {} game(s) for an owner archive; this commits or rolls back with it", ids.size());
        return ids;
    }
}
