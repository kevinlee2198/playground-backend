package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.Game;
import java.time.Instant;

public interface GameLifecycleService {
    Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal);

    Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal);

    Game cancelGame(Long gameId, String note, PlaygroundPrincipal principal);

    Game resumeGame(Long gameId, PlaygroundPrincipal principal);
}
