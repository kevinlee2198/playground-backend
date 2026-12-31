package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.core.service.TeamRosterChanges;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
class TeamRosterChangesImpl implements TeamRosterChanges {

    private final LeagueTeamPlayerRepository playerRepository;
    private final MembershipRepository membershipRepository;

    @Autowired
    TeamRosterChangesImpl(LeagueTeamPlayerRepository playerRepository, MembershipRepository membershipRepository) {
        this.playerRepository = playerRepository;
        this.membershipRepository = membershipRepository;
    }

    @Override
    public List<TimeOnTeam> since(Collection<Long> leagueTeamIds, Instant since) {
        return playerRepository.findNotEndedBefore(leagueTeamIds, since).stream()
                .map(player -> new TimeOnTeam(
                        player.getTeamId(), player.getPerson(), player.getJoinedAt(), player.getEndedAt()))
                .toList();
    }

    @Override
    public List<Person> leftLeagueSince(Long leagueId, Instant since) {
        return membershipRepository.findPersonsWhoLeftSince(leagueId, since);
    }
}
