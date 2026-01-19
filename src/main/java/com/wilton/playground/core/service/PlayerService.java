package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.service.dto.CreatePlayerRequest;
import com.wilton.playground.core.service.dto.UpdatePlayerRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface PlayerService {
    /**
     * Get player from ID
     *
     * @param id player ID
     * @param principal the user making the request
     * @return player of interest
     */
    Optional<Player> getPlayer(Long id, PlaygroundPrincipal principal);

    /**
     * Get player from ID. No Authorization checks are performed
     *
     * @param id player ID
     * @return player of interest
     */
    Optional<Player> getPlayer(Long id);

    /**
     * Get player from ID
     *
     * @param id player ID
     * @param principal the user making the request
     * @return player of interest
     * @throws ResourceNotFoundException if player does not exist
     */
    Player getPlayerStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    /**
     * Get player from ID. Does not perform any permission checks
     *
     * @param id player ID
     * @return player of interest
     * @throws ResourceNotFoundException if player does not exist
     */
    Player getPlayerStrict(Long id) throws ResourceNotFoundException;

    /**
     * Get player from the user who created it
     *
     * @param principal the user who created the email
     * @return player of interest
     */
    Optional<Player> getPlayer(PlaygroundPrincipal principal);

    Window<Player> getPlayers(Set<Long> ids, Scrollable scrollable);

    Window<Player> getPlayersForUsers(Set<String> userIds, Scrollable scrollable);

    Player createPlayer(CreatePlayerRequest request, PlaygroundPrincipal principal);

    /**
     * Saves changes to a player
     * Creates new player in DB if does not exist, updates if it does
     *
     * @param request attributes on the player to be saved
     * @param principal         user making the request
     * @return saved player
     */
    Player updatePlayer(UpdatePlayerRequest request, PlaygroundPrincipal principal);

    /**
     * Deletes the player of the current authenticated user
     *
     * @param id player ID
     * @param principal the user making the request
     * @return the deleted player
     */
    Optional<Player> deletePlayer(Long id, PlaygroundPrincipal principal);
}
