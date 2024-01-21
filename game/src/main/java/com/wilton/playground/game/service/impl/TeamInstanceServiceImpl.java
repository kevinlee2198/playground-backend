package com.wilton.playground.game.service.impl;

import com.cosium.spring.data.jpa.entity.graph.domain2.DynamicEntityGraph;
import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.TeamInstance;
import com.wilton.playground.game.repository.TeamInstanceRepository;
import com.wilton.playground.game.service.TeamInstanceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TeamInstanceServiceImpl implements TeamInstanceService {
    private final TeamInstanceRepository teamInstanceRepository;

    private static final Logger logger = LoggerFactory.getLogger(TeamInstanceServiceImpl.class);

    @Autowired
    public TeamInstanceServiceImpl(TeamInstanceRepository teamInstanceRepository) {
        this.teamInstanceRepository = teamInstanceRepository;
    }

    @Override
    public Map<Long, List<TeamInstance>> getTeamInstancesByGameIds(Set<Long> gameIds) {
        return teamInstanceRepository.findAllByGame_IdIn(gameIds, DynamicEntityGraph.loading().addPath("game").build())
                .stream()
                .collect(Collectors.groupingBy(teamInstance -> teamInstance.getGame().getId()));
    }

    @Override
    public Map<Long, List<Player>> getPlayersInTeamInstances(Set<Long> teamInstanceIds) {
        logger.info("getPlayersInTeamInstances {}", teamInstanceIds);
        return teamInstanceRepository.findAllByIdIn(teamInstanceIds, DynamicEntityGraph.loading().addPath("players").build())
                .stream()
                .collect(Collectors.toMap(
                        TeamInstance::getId,
                        teamInstance -> new ArrayList<>(teamInstance.getPlayers())
                ));
    }
}
