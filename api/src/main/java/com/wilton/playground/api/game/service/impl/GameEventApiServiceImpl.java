package com.wilton.playground.api.game.service.impl;

import com.wilton.playground.api.game.service.GameEventApiService;
import com.wilton.playground.common.game.GameStateConstants;
import com.wilton.playground.game.state.GameEventService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class GameEventApiServiceImpl implements GameEventApiService {
    private final GameEventService gameEventService;

    @Autowired
    public GameEventApiServiceImpl(GameEventService gameEventService) {
        this.gameEventService = gameEventService;
    }

    @Override
    public boolean startGame(Long gameId) {
        return gameEventService.triggerEvent(gameId, GameStateConstants.GameEvent.START);
    }

    @Override
    public boolean finishGame(Long gameId) {
        return gameEventService.triggerEvent(gameId, GameStateConstants.GameEvent.FINISH);
    }
}
