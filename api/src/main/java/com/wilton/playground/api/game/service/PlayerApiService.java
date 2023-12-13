package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import org.springframework.security.oauth2.jwt.Jwt;

public interface PlayerApiService {

    /**
     * Get player from ID
     *
     * @param id player ID
     * @return player of interest
     * @throws ResourceNotFoundException if cannot find player with the specified id
     */
    PlayerDto.Response.Full getPlayer(Long id);

    /**
     * Get player for the user making the request
     *
     * @param principal the current user
     * @return player of interest
     * @throws ResourceNotFoundException if cannot find player with the specified email
     */
    PlayerDto.Response.Full getPlayer(Jwt principal);

    /**
     * Creates a player from an API request
     *
     * @param principal         user making the request
     * @param savePlayerRequest player request to be saved
     * @return saved player
     */
    PlayerDto.Response.Full createNewPlayer(Jwt principal, PlayerDto.Request.Save savePlayerRequest);

    /**
     * Saves a player
     * Creates new player in DB if does not exist, updates if it does
     *
     * @param principal         user making the request
     * @param id                id of player to update
     * @param savePlayerRequest player to save
     * @return saved player
     */
    PlayerDto.Response.Full savePlayer(Jwt principal, Long id, PlayerDto.Request.Save savePlayerRequest);

    /**
     * Deletes a player
     *
     * @param principal user making the request
     * @param id        player ID to be deleted
     */
    void deletePlayer(Jwt principal, Long id);
}
