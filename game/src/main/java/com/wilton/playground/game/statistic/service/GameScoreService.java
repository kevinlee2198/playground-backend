package com.wilton.playground.game.statistic.service;

import com.wilton.playground.domain.game.Game;
import com.wilton.playground.game.statistic.service.dto.GameScore;

import java.util.Optional;
import java.util.Set;

public interface GameScoreService {

    /**
     *
     * @param game
     * @return
     */
    Optional<GameScore> getGameScore(Game game);

    /**
     * Get the scores for each game
     * @param games the games to get scores for
     * @return the scores for the games
     */
    Set<GameScore> getGameScores(Set<Game> games);
}
