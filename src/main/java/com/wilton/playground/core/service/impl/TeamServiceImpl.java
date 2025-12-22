package com.wilton.playground.core.service.impl;

import com.wilton.playground.core.domain.Player;
import com.wilton.playground.core.domain.Team;
import com.wilton.playground.core.repository.TeamRepository;
import com.wilton.playground.core.service.TeamService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class TeamServiceImpl implements TeamService {
    private final TeamRepository teamRepository;

    @Autowired
    public TeamServiceImpl(TeamRepository teamRepository) {
        this.teamRepository = teamRepository;
    }

    @Override
    public Map<Long, List<Team>> getTeamsByGameIds(Set<Long> gameIds) {
        return teamRepository.findAllByGame_IdIn(gameIds).stream()
                .collect(Collectors.groupingBy(team -> team.getGame().getId()));
    }

    @Override
    public Map<Long, List<Player>> getPlayersInTeams(Set<Long> teamIds) {
        return teamRepository.findAllByIdIn(teamIds).stream()
                .collect(Collectors.toMap(Team::getId, team -> new ArrayList<>(team.getPlayers())));
    }
}
