package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;

import java.util.Optional;

public interface PlayerService {
    /**
     * Get player from ID
     *
     * @param id player ID
     * @return player of interest
     */
    Optional<Player> getPlayer(Long id);

    /**
     * Get player from owner's email
     *
     * @param email the email of the user who created the player
     * @return player of interest
     */
    Optional<Player> getPlayer(String email);

    /**
     * Saves changes to a player
     * Creates new player in DB if does not exist, updates if it does
     *
     * @param playerSaveRequest attributes on the player to be saved
     * @return saved player
     */
    Player savePlayer(PlayerSaveRequest playerSaveRequest);

    /**
     * Deletes a player
     *
     * @param id player ID to be deleted
     */
    void deletePlayer(Long id);
}
