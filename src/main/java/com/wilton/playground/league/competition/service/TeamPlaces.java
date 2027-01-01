package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Set;

public interface TeamPlaces {

    void leaveTeam(Long leagueId, LeagueTeam team, LeagueTeamPlayer player, Long actorUserId);

    void leaveLeague(Long leagueId, Person person, Instant endedAt, Long actorUserId);

    Set<Long> passToAccount(Long leagueId, Person typedName, Person account, Instant now);

    void returnToTypedName(Person typedName, Long userId);

    void endCaptaincy(LeagueTeamPlayer captain, Long actorUserId);
}
