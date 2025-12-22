package com.wilton.playground.core.service;

import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.Team;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface TeamService {
    /**
     * Get team instances by id
     * @param gameIds game ids
     * @return map of game id to teams in the game
     */
    Map<Long, List<Team>> getTeamsByGameIds(Set<Long> gameIds);

    /**
     * Get players in team instances
     * @param teamIds team instance ids
     * @return map of team id to players in the team
     */
    Map<Long, List<Player>> getPlayersInTeams(Set<Long> teamIds);
}
