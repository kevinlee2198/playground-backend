package com.wilton.playground.game.state;

import com.wilton.playground.common.game.GameStateConstants;

public interface GameEventService {
    /**
     * Trigger an event to occur for a game that will change the game's state
     * @param gameId The game id
     * @param gameEvent The event is
     * @return true if the event + state change is successful, false otherwise
     */
    boolean triggerEvent(Long gameId, GameStateConstants.GameEvent gameEvent);
}
