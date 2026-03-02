package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.time.Instant;

public interface GameLifecycleService {
    Game startGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game endGame(Long id, Instant eventTime, PlaygroundPrincipal principal);

    Game finalizeGameResults(Long gameId, PlaygroundPrincipal principal);

    Game unfinalizeGameResults(Long gameId, PlaygroundPrincipal principal);
}
