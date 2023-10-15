package com.wilton.playground.game.service.impl;

import com.wilton.playground.game.domain.Player;
import com.wilton.playground.game.domain.Team;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.TeamService;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TeamServiceImpl implements TeamService {
    private final TeamRepository teamRepository;
    private final PlayerRepository playerRepository;

    @Autowired
    public TeamServiceImpl(TeamRepository teamRepository, PlayerRepository playerRepository) {
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
    }

    @Override
    public Optional<Team> getTeam(Long id) {
        return teamRepository.findById(id);
    }

    @Override
    public List<Team> getTeams(Set<Long> ids) {
        return teamRepository.findAllById(ids);
    }

    @Override
    @Transactional
    public Team saveTeam(TeamSaveRequest teamSaveRequest) {
        return teamRepository.save(convertTeamSaveRequestToTeam(teamSaveRequest));
    }

    private Team convertTeamSaveRequestToTeam(TeamSaveRequest teamSaveRequest) {
        Team detachedTeam = new Team(teamSaveRequest);
        detachedTeam.setPlayers(getPlayersInTeam(teamSaveRequest.getPlayerIds()));
        return detachedTeam;
    }

    private Set<Player> getPlayersInTeam(Collection<Long> playerIds) {
        if (CollectionUtils.isEmpty(playerIds)) {
            return Collections.emptySet();
        }
        // todo - check max number of players in a team

        return playerIds.stream()
                .map(playerRepository::getReferenceById)
                .collect(Collectors.toSet());
    }

    @Override
    public void deleteTeam(Long id) {
        teamRepository.deleteById(id);
    }
}
