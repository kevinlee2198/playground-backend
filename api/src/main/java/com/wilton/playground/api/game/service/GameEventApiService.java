package com.wilton.playground.api.game.service;

public interface GameEventApiService {
    /**
     * Start a game
     * @param gameId the game id
     * @return true if starting the game was successful
     *         false if the game was already started
     */
    boolean startGame(Long gameId);

    /**
     * Finish a game
     * @param gameId the game id
     * @return true if finishing the game was successful
     *         false if the game was already finished
     */
    boolean finishGame(Long gameId);
}
