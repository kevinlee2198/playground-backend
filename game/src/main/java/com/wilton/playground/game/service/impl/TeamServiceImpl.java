package com.wilton.playground.game.service.impl;

import com.wilton.playground.domain.game.Player;
import com.wilton.playground.domain.game.Team;
import com.wilton.playground.game.repository.PlayerRepository;
import com.wilton.playground.game.repository.TeamRepository;
import com.wilton.playground.game.service.TeamService;
import com.wilton.playground.game.service.dto.TeamSaveRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.convert.ConversionService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.util.Collection;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;

import static java.util.stream.Collectors.toSet;

@Service
public class TeamServiceImpl implements TeamService {
    private final TeamRepository teamRepository;
    private final PlayerRepository playerRepository;
    private final ConversionService conversionService;

    @Autowired
    public TeamServiceImpl(TeamRepository teamRepository, PlayerRepository playerRepository, ConversionService conversionService) {
        this.teamRepository = teamRepository;
        this.playerRepository = playerRepository;
        this.conversionService = conversionService;
    }

    @Override
    public Optional<Team> getTeam(Long id) {
        return teamRepository.findById(id);
    }

    @Override
    @Transactional
    public Team saveTeam(Jwt principal, TeamSaveRequest teamSaveRequest) {
        return teamRepository.save(convertTeamSaveRequestToTeam(teamSaveRequest));
    }

    private Team convertTeamSaveRequestToTeam(TeamSaveRequest teamSaveRequest) {
        Team detachedTeam = conversionService.convert(teamSaveRequest, Team.class);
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
                .collect(toSet());
    }

    @Override
    public void deleteTeam(Jwt principal, Long id) {
        teamRepository.deleteById(id);
    }
}
