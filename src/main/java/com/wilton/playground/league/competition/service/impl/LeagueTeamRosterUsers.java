package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.repository.LeaguePlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class LeagueTeamRosterUsers {

    private final LeagueTeamRosterRepository rosterRepository;
    private final LeaguePlayerRepository playerRepository;

    @Autowired
    LeagueTeamRosterUsers(LeagueTeamRosterRepository rosterRepository, LeaguePlayerRepository playerRepository) {
        this.rosterRepository = rosterRepository;
        this.playerRepository = playerRepository;
    }

    Set<Long> realUserIdsForTeam(Long teamId) {
        List<Long> playerIds = rosterRepository.findByTeamIdAndRemovedAtIsNull(teamId).stream()
                .map(LeagueTeamRoster::getPlayerId)
                .toList();
        return playerRepository.findByIdIn(playerIds).stream()
                .map(LeaguePlayer::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }
}
