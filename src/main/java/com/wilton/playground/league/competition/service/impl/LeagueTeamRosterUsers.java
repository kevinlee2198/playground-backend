package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.league.competition.repository.LeagueTeamRosterRepository;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class LeagueTeamRosterUsers {

    private final LeagueTeamRosterRepository rosterRepository;

    @Autowired
    LeagueTeamRosterUsers(LeagueTeamRosterRepository rosterRepository) {
        this.rosterRepository = rosterRepository;
    }

    Set<Long> realUserIdsForTeam(Long teamId) {
        return rosterRepository.findUserIdsOnTeam(teamId);
    }
}
