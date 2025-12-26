package com.wilton.playground.core.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.ResourceNotFoundException;
import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.Team;
import com.wilton.playground.core.service.dto.TeamSaveRequest;
import com.wilton.playground.user.domain.PlaygroundUser;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface TeamService {
    Optional<Team> getTeam(Long id);

    Team getTeamStrict(Long id) throws ResourceNotFoundException;

    /**
     * Save teams
     * @param teamSaveRequests
     * @param principal
     * @return
     */
    List<Team> saveTeams(List<TeamSaveRequest> teamSaveRequests, PlaygroundUser principal);

    /**
     * Get teams by the game ID
     * @param gameId game id
     * @param scrollable information needed to scroll through teams
     * @return map of game id to teams in the game
     */
    Window<Team> getTeamsByGameId(Long gameId, Scrollable scrollable);

    /**
     * Get players in teams
     * @param teamIds team ids
     * @return map of team id to players in the team
     */
    Map<Long, List<Player>> getPlayersInTeams(Set<Long> teamIds);
}
