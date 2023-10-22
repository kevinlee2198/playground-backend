package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.Game;
import com.wilton.playground.game.domain.TeamInstance;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamInstanceRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.TeamInstanceService;
import com.wilton.playground.game.service.dto.TeamInstanceSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TeamInstanceServiceImpl implements TeamInstanceService {
    private final TeamInstanceRepository teamInstanceRepository;
    private final PlayerRepository playerRepository;
    private final TeamRepository teamRepository;

    @Autowired
    public TeamInstanceServiceImpl(TeamInstanceRepository teamInstanceRepository, PlayerRepository playerRepository, TeamRepository teamRepository) {
        this.teamInstanceRepository = teamInstanceRepository;
        this.playerRepository = playerRepository;
        this.teamRepository = teamRepository;
    }

    @Override
    public List<TeamInstance> getTeamInstances(Set<Long> ids) {
        return teamInstanceRepository.findAllById(ids);
    }

    @Override
    public List<TeamInstance> saveTeamInstances(Game game, Set<TeamInstanceSaveRequest> saveRequests) {
        List<TeamInstance> teamInstances = teamInstanceRepository.saveAll(saveRequests.stream()
                .map(saveRequest -> convertTeamInstances(game, saveRequest))
                .collect(Collectors.toSet()));
        game.setTeamInstances(new HashSet<>(teamInstances));
        return teamInstances;
    }

    private TeamInstance convertTeamInstances(Game game, TeamInstanceSaveRequest saveRequest) {
        TeamInstance detachedInstance = new TeamInstance(saveRequest);
        detachedInstance.setGame(game);
        detachedInstance.setPlayers(saveRequest.getPlayerIds()
                .stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet()));

        if (saveRequest.getTeamId() != null) {
            detachedInstance.setTeam(teamRepository.getReferenceById(saveRequest.getTeamId()));
        }
        return detachedInstance;
    }
}

