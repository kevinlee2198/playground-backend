package com.wilton.playground.api.graphql.game.service;

import com.wilton.playground.api.graphql.game.dto.PlayerGraphQLDto;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * GraphQl Data fetcher for the Player entity
 */
public interface PlayerDataFetcher {
    /**
     * Get a player from DB
     * @param id ID of the player
     * @return the player with the selected ID
     * @throws ResourceNotFoundException if player cannot be found
     */
    PlayerGraphQLDto player(Long id);

    /**
     * Get the currently logged in player
     * @param principal the logged in principal
     * @return the currently logged in player
     * @throws AccessDeniedException if caller is not logged in
     * @throws ResourceNotFoundException if player cannot be found
     */
    PlayerGraphQLDto currentPlayer(Jwt principal);
}
