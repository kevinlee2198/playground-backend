package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Game;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.time.Instant;

public interface GameLifecycleService {
    Game startGame(Long id, Instant eventTime, PlaygroundUser principal);

    Game endGame(Long id, Instant eventTime, PlaygroundUser principal);
}
