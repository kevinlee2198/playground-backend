package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.SaveGameInput;
import com.wilton.playground.api.graphql.game.dto.SaveGameResponse;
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
}
