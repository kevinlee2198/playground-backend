package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.domain.IndividualParticipant;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.CreateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateIndividualParticipantRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface GameParticipantService {
    /**
     * Get a team instance
     *
     * @param id
     * @param principal the user making the request
     * @return
     */
    Optional<TeamInstance> getTeamInstance(Long id, PlaygroundPrincipal principal);

    TeamInstance getTeamInstanceStrict(Long id, PlaygroundPrincipal principal) throws ResourceNotFoundException;

    IndividualParticipant getIndividualParticipantStrict(Long id, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    boolean isPlayerInGame(Long playerId, Long gameId, PlaygroundPrincipal principal);

    Map<Long, Boolean> arePlayersInGame(Set<Long> playerIds, Long gameId, PlaygroundPrincipal principal);

    IndividualParticipant createIndividualParticipant(
            CreateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    TeamInstance createTeamInstance(CreateTeamInstanceRequest request, PlaygroundPrincipal principal);

    List<TeamInstance> createTeamInstances(List<CreateTeamInstanceRequest> requests, PlaygroundPrincipal principal);

    /**
     * Save team instances
     * @param request
     * @param principal
     * @return
     */
    TeamInstance updateTeamInstance(UpdateTeamInstanceRequest request, PlaygroundPrincipal principal);

    /**
     * Save team instances
     * @param request
     * @param principal
     * @return
     */
    List<TeamInstance> updateTeamInstances(List<UpdateTeamInstanceRequest> request, PlaygroundPrincipal principal);

    /**
     * Update individual participant
     * @param request
     * @param principal
     * @return
     */
    IndividualParticipant updateIndividualParticipant(
            UpdateIndividualParticipantRequest request, PlaygroundPrincipal principal);

    /**
     * Update individual participants
     * @param requests
     * @param principal
     * @return
     */
    List<IndividualParticipant> updateIndividualParticipants(
            List<UpdateIndividualParticipantRequest> requests, PlaygroundPrincipal principal);

    Optional<IndividualParticipant> deleteIndividualParticipant(Long id, PlaygroundPrincipal principal);

    List<IndividualParticipant> deleteIndividualParticipants(Set<Long> ids, PlaygroundPrincipal principal);

    Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal);

    List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal);

    /**
     * Get team instances by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through team instances
     * @param principal the user making the request
     * @return map of game id to team instances in the game
     */
    Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Get team instances by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through team instances
     * @param principal the user making the request
     * @return map of game id to team instances in the game
     */
    Window<IndividualParticipant> getIndividualParticipantsByGameId(
            Long gameId, Scrollable scrollable, PlaygroundPrincipal principal);

    /**
     * Get players in team instances
     * @param teamIds team instance ids
     * @param principal the user making the request
     * @return map of team instance id to players in the team instance
     */
    Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamIds, PlaygroundPrincipal principal);

    /**
     * Add a player to a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the players collection. Idempotent — adding a
     * player already on the team is a no-op.
     *
     * @param teamInstanceId the team instance to add the player to
     * @param playerId the player to add
     * @param principal the authenticated user
     * @return the updated team instance with players eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance addPlayerToTeamInstance(Long teamInstanceId, Long playerId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Add multiple players to a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the players collection. Idempotent — players already
     * on the team are silently skipped.
     *
     * @param teamInstanceId the team instance to add players to
     * @param playerIds the players to add
     * @param principal the authenticated user
     * @return the updated team instance with players eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance addPlayersToTeamInstance(Long teamInstanceId, Set<Long> playerIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Remove a player from a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the players collection. Removing a player not on the
     * team is a no-op.
     *
     * @param teamInstanceId the team instance to remove the player from
     * @param playerId the player to remove
     * @param principal the authenticated user
     * @return the updated team instance with players eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance removePlayerFromTeamInstance(Long teamInstanceId, Long playerId, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;

    /**
     * Remove multiple players from a team instance. Operates directly on the join table to avoid
     * concurrency issues with loading the players collection. Players not on the team are
     * silently skipped.
     *
     * @param teamInstanceId the team instance to remove players from
     * @param playerIds the players to remove
     * @param principal the authenticated user
     * @return the updated team instance with players eagerly loaded
     * @throws ResourceNotFoundException if the team instance does not exist
     */
    TeamInstance removePlayersFromTeamInstance(Long teamInstanceId, Set<Long> playerIds, PlaygroundPrincipal principal)
            throws ResourceNotFoundException;
}
