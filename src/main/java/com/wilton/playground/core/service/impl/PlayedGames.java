package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameStatsPresence;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class PlayedGames {

    private final GameRepository gameRepository;
    private final GameStatsPresence gameStatsPresence;

    @Autowired
    PlayedGames(GameRepository gameRepository, GameStatsPresence gameStatsPresence) {
        this.gameRepository = gameRepository;
        this.gameStatsPresence = gameStatsPresence;
    }

    Set<Long> among(Collection<Long> gameIds) {
        if (gameIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> played = new HashSet<>(gameRepository.findIdsWithAResultOrAScoreAmong(gameIds));
        played.addAll(withNumbersAmong(gameIds));
        return played;
    }

    Set<Long> withNumbersAmong(Collection<Long> gameIds) {
        return gameStatsPresence.findGamesWithNumbersAmong(gameIds);
    }
}
