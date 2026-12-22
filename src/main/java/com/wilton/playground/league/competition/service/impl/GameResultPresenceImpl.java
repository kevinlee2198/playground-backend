package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.GameResultPresence;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import java.util.Collection;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class GameResultPresenceImpl implements GameResultPresence {

    private final GameResultRepository gameResultRepository;

    @Autowired
    public GameResultPresenceImpl(GameResultRepository gameResultRepository) {
        this.gameResultRepository = gameResultRepository;
    }

    @Override
    public Set<Long> gameIdsWithResult(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Set.of();
        }
        return gameResultRepository.findIdsByIdIn(gameIds);
    }
}
