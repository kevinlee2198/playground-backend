package com.wilton.playground.game.service;

import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;

import java.util.List;
import java.util.Map;
import java.util.Set;

public interface TeamInstanceService {
    /**
     * Get team instances by id
     * @param gameIds game ids
     * @return map of game id to team instances in the game
     */
    Map<Long, List<TeamInstance>> getTeamInstancesByGameIds(Set<Long> gameIds);

    /**
     * Get players in team instances
     * @param teamInstanceIds team instance ids
     * @return map of team instance id to players in the team
     */
    Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamInstanceIds);
}
