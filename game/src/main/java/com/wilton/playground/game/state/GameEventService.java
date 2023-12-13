package com.wilton.playground.game.state;

import org.springframework.security.oauth2.jwt.Jwt;

import static com.wilton.playground.common.game.GameStateConstants.GameEvent;

public interface GameEventService {
    /**
     * Trigger an event to occur for a game that will change the game's state
     *
     * @param principal the user who is triggering the event
     * @param gameId    The game id
     * @param gameEvent The event is
     * @return true if the event + state change is successful, false otherwise
     */
    boolean triggerEvent(Jwt principal, Long gameId, GameEvent gameEvent);
}
