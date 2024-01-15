package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.SavePlayerInput;
import com.wilton.playground.api.graphql.game.dto.SavePlayerResponse;
import org.springframework.security.oauth2.jwt.Jwt;

public interface PlayerMutation {
    /**
     * Saves a player
     * Creates a new player if the id is null
     * Updates a player if the id is provided
     * @param principal the user making the request
     * @param input information to update the player
     * @return the updated player
     */
    SavePlayerResponse savePlayer(Jwt principal, SavePlayerInput input);
}
