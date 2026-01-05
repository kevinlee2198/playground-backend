package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.TeamInstance;
import com.wilton.playground.core.service.dto.CreateTeamInstanceRequest;
import com.wilton.playground.core.service.dto.UpdateTeamInstanceRequest;
import com.wilton.playground.user.PlaygroundPrincipal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface TeamInstanceService {
    /**
     * Get a team instance
     *
     * @param id
     * @return
     */
    Optional<TeamInstance> getTeamInstance(Long id);

    TeamInstance getTeamInstanceStrict(Long id) throws ResourceNotFoundException;

    boolean isPlayerInGame(Long playerId, Long gameId);

    Map<Long, Boolean> arePlayersInGame(Set<Long> playerIds, Long gameId);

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

    Optional<TeamInstance> deleteTeamInstance(Long id, PlaygroundPrincipal principal);

    List<TeamInstance> deleteTeamInstances(Set<Long> ids, PlaygroundPrincipal principal);

    /**
     * Get team instances by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through team instances
     * @return map of game id to team instances in the game
     */
    Window<TeamInstance> getTeamInstancesByGameId(Long gameId, Scrollable scrollable);

    /**
     * Get players in team instances
     * @param teamIds team instance ids
     * @return map of team instance id to players in the team instance
     */
    Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamIds);
}
