package com.wilton.playground.core.service;

import java.util.Collection;
import java.util.Map;
import java.util.Optional;

/**
 * Sport-polymorphic winner resolver consumed by the league module's standings + result-reporting
 * flows. Reads sport-specific {@code *TeamMetadata} score fields and returns the winning
 * {@code TeamInstance.id}, or empty when no winner can be determined.
 *
 * <p>"No winner" covers: scores tied, scores not yet entered (defaults of 0/0 for non-DRAW
 * sports — see {@code Game.sportAllowsDraws}), the game has fewer or more than two team
 * instances, or the sport is not yet supported.
 *
 * <p>Forfeited games are not consulted here — {@code GameResult.forfeitWinnerTeamInstanceId}
 * carries the winner directly and bypasses this service.
 */
public interface GameOutcomeService {

    /** Single-game variant. Returns empty when the game is missing or has no determinable winner. */
    Optional<Long> getGameWinner(Long gameId);

    /**
     * Batch variant for standings aggregation. Each input game maps to either the winning
     * {@code TeamInstance.id} or empty (same rules as the single-game variant). Games not found
     * are omitted from the returned map.
     */
    Map<Long, Optional<Long>> getGameWinners(Collection<Long> gameIds);

    /**
     * The aggregate score of each of the game's team instances, keyed by {@code TeamInstance.id}: the values
     * the winner resolution compares. Every team instance has an entry (0 when it has no score row, as in
     * winner resolution). Empty when the game is missing.
     */
    Map<Long, Integer> getTeamScores(Long gameId);
}
