package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.EndGameInput;
import com.wilton.playground.api.graphql.game.dto.EndGameResponse;
import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
import com.wilton.playground.api.graphql.game.dto.StartGameInput;
import com.wilton.playground.api.graphql.game.dto.StartGameResponse;
import org.springframework.security.oauth2.jwt.Jwt;

public interface GameMutation {
    /**
     * Save a game
     * The game must not have been started yet
     * @param principal user making the request
     * @param input the game to be saved
     * @return the saved game
     */
    SaveGameResponse saveGame(Jwt principal, SaveGameInput input);

    /**
     * Start a game
     * @param principal user making the request
     * @param input the game to start
     * @return true if game was started successfully
     */
    StartGameResponse startGame(Jwt principal, StartGameInput input);

    /**
     * End a game
     * @param principal user making the request
     * @param input the game to end
     * @return true if game was ended successfully
     */
    EndGameResponse endGame(Jwt principal, EndGameInput input);
}
