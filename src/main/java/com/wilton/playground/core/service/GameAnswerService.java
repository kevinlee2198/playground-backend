package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.domain.GameAnswer;
import com.wilton.playground.core.domain.GameAthlete;
import com.wilton.playground.core.service.dto.AnswersOfGame;
import com.wilton.playground.core.service.dto.GivenAnswer;
import java.util.Collection;
import java.util.Map;
import java.util.Set;

public interface GameAnswerService {

    Game answer(Long gameId, GameAnswer answer, Long sideId, String token, PlaygroundPrincipal principal);

    /** One entry for each game that exists. The caller has checked that the viewer may read them. */
    Map<Long, AnswersOfGame> answersByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer);

    Map<Long, GameAthlete> ownPlacesByGameId(Set<Long> gameIds, PlaygroundPrincipal viewer);

    Set<GivenAnswer> findKnownAnswers(Collection<GivenAnswer> answers, PlaygroundPrincipal viewer);

    Set<Long> findOwnPlacesAmong(Set<Long> athleteIds, PlaygroundPrincipal viewer);

    Map<Long, Integer> waitingPositions(Collection<GivenAnswer> answers, PlaygroundPrincipal viewer);
}
