package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import java.time.Instant;

public interface TeamPlaces {

    void leaveTeam(Long leagueId, LeagueTeamPlayer player, Long actorUserId);

    void leaveLeague(Long leagueId, Long personId, Instant endedAt, Long actorUserId);

    void endCaptaincy(LeagueTeamPlayer captain, Long actorUserId);
}
