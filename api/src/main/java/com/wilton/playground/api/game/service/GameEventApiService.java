package com.wilton.playground.api.game.service;

import org.springframework.security.oauth2.jwt.Jwt;

public interface GameEventApiService {
    /**
     * Start a game
     *
     * @param principal the user starting the game
     * @param gameId    the game id
     * @return true if starting the game was successful
     * false if the game was already started
     */
    boolean startGame(Jwt principal, Long gameId);

    /**
     * Finish a game
     *
     * @param principal the user ending the game
     * @param gameId    the game id
     * @return true if finishing the game was successful
     * false if the game was already finished
     */
    boolean finishGame(Jwt principal, Long gameId);
}
