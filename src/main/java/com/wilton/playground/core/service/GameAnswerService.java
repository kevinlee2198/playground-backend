package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.dto.AnswersOfGame;
import java.util.Map;
import java.util.Set;

public interface GameAnswerService {

    Game answer(Long gameId, GameAnswer answer, Long sideId, PlaygroundPrincipal principal);

    /** One entry for each game that exists. The caller has checked that the viewer may read them. */
    Map<Long, AnswersOfGame> answersByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer);

    /** Each with its person. */
    Map<Long, GameAthlete> ownPlacesByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer);

    /** The games among these where the viewer may know what somebody who plays answered. */
    Set<Long> findGamesWithKnownAnswers(Set<Long> gameIds, PlaygroundPrincipal viewer);

    /** By the id of the athlete, from 1. */
    Map<Long, Integer> waitingPositions(Set<Long> gameIds);
}
