package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;

public interface TeamPlaces {

    void leaveTeam(Long leagueId, LeagueTeamPlayer player, Long actorUserId);

    void leaveLeague(Long leagueId, Person person, Instant endedAt, Long actorUserId);

    void endCaptaincy(LeagueTeamPlayer captain, Long actorUserId);
}
