package com.wilton.playground.game.service;

import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.TeamInstance;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;

import java.util.List;
import java.util.Set;

public interface TeamInstanceService {
    /**
     * Get team instances from team instance ids
     *
     * @param ids team instance ids
     * @return list of team instance models
     */
    List<TeamInstance> getTeamInstances(Set<Long> ids);

    /**
     * Saves team instances
     * @param game the game that the teams are playing in
     * @param saveRequests the teams to save
     * @return the saved team instances
     */
    List<TeamInstance> saveTeamInstances(Game game, Set<TeamInstanceSaveRequest> saveRequests);
}
