package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.service.GameEventApiService;
import com.wilton.playground.game.state.GameEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

import static com.wilton.playground.common.game.GameStateConstants.GameEvent;

@Service
public class GameEventApiServiceImpl implements GameEventApiService {
    private final GameEventService gameEventService;

    @Autowired
    public GameEventApiServiceImpl(GameEventService gameEventService) {
        this.gameEventService = gameEventService;
    }

    @Override
    public boolean startGame(Jwt principal, Long gameId) {
        return gameEventService.triggerEvent(principal, gameId, GameEvent.START);
    }

    @Override
    public boolean finishGame(Jwt principal, Long gameId) {
        return gameEventService.triggerEvent(principal, gameId, GameEvent.FINISH);
    }
}
