package com.wilton.playground.api.game.service;

import com.wilton.playground.api.game.controller.dto.PlayerDto;
import com.wilton.playground.common.exception.ResourceNotFoundException;

public interface PlayerApiService {

    /**
     * Get player from ID
     *
     * @param id player ID
     * @return player model of interest
     * @throws ResourceNotFoundException if cannot find player with the specified id
     */
    PlayerDto.Response.Full getPlayer(Long id);

    /**
     * Creates a player from an API request
     *
     * @param savePlayerRequest player request to be saved
     * @return saved player
     */
    PlayerDto.Response.Full createNewPlayer(PlayerDto.Request.Save savePlayerRequest);

    /**
     * Saves a player model
     * Creates new player in DB if does not exist, updates if it does
     *
     * @param id                id of player to update
     * @param savePlayerRequest player model to save
     * @return saved player
     */
    PlayerDto.Response.Full savePlayer(Long id, PlayerDto.Request.Save savePlayerRequest);

    /**
     * Deletes a player
     *
     * @param id player ID to be deleted
     */
    void deletePlayer(Long id);
}
