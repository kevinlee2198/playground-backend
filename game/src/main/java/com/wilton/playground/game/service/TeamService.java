package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.service.dto.TeamSaveRequest;

import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface TeamService {
    /**
     * Get team from ID
     *
     * @param id team ID
     * @return specified team
     */
    Optional<Team> getTeam(Long id);

    /**
     * Get teams by ids
     *
     * @param ids ids of the teams to get
     * @return specified teams
     */
    List<Team> getTeams(Set<Long> ids);

    /**
     * Saves changes to a team
     * Creates a new team if it does not exist, otherwise updates it
     *
     * @param teamSaveRequest team to be saved
     * @return saved team
     */
    Team saveTeam(TeamSaveRequest teamSaveRequest);

    /**
     * Deletes a team
     *
     * @param id team ID
     */
    void deleteTeam(Long id);
}
