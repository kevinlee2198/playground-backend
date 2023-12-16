package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.service.dto.PlayerSaveRequest;
import org.springframework.security.oauth2.jwt.Jwt;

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
     * Get player from the user who created it
     *
     * @param principal the user who created the email
     * @return player of interest
     */
    Optional<Player> getPlayer(Jwt principal);

    /**
     * Saves changes to a player
     * Creates new player in DB if does not exist, updates if it does
     *
     * @param principal         user making the request
     * @param playerSaveRequest attributes on the player to be saved
     * @return saved player
     */
    Player savePlayer(Jwt principal, PlayerSaveRequest playerSaveRequest);

    /**
     * Deletes a player
     *
     * @param principal user making the request
     * @param id        player ID to be deleted
     */
    void deletePlayer(Jwt principal, Long id);
}
