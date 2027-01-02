package com.wilton.playground.core.service.impl;

import com.wilton.playground.common.exception.RateLimitedException;
import com.wilton.playground.core.domain.GameChange;
import com.wilton.playground.core.domain.GameChangeAction;
import com.wilton.playground.core.repository.GameChangeRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class GameChanges {

    private static final int SENT_OR_OBJECTED_A_DAY = 10;
    private static final Set<GameChangeAction> LIMITED =
            Set.of(GameChangeAction.RESULT_SENT, GameChangeAction.RESULT_OBJECTED);
    private static final Set<GameChangeAction> MADE_IT_COUNT =
            Set.of(GameChangeAction.RESULT_CONFIRMED, GameChangeAction.SCORE_SET, GameChangeAction.GAME_FORFEITED);

    private final GameChangeRepository gameChangeRepository;

    @Autowired
    GameChanges(GameChangeRepository gameChangeRepository) {
        this.gameChangeRepository = gameChangeRepository;
    }

    void record(GameChange change) {
        gameChangeRepository.save(change);
    }

    Set<Long> gameIdsThatEverCounted(Set<Long> gameIds) {
        return gameIds.isEmpty() ? Set.of() : gameChangeRepository.findGameIdsWithActionIn(gameIds, MADE_IT_COUNT);
    }

    void requireMaySendOrObject(Long gameId, Long userId) {
        Instant aDayAgo = Instant.now().minus(Duration.ofDays(1));
        if (gameChangeRepository.countByGameIdAndByUserIdAndActionInAndChangedAtAfter(gameId, userId, LIMITED, aDayAgo)
                >= SENT_OR_OBJECTED_A_DAY) {
            throw new RateLimitedException("Too many results sent or objected to in one game in a day");
        }
    }
}
