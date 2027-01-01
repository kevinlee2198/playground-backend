package com.wilton.playground.league.competition.service;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Set;

public interface TeamPlaces {

    void leaveTeam(Long leagueId, LeagueTeam team, LeagueTeamPlayer player, Long actorUserId);

    void leaveLeague(Long leagueId, Person person, Instant endedAt, Long actorUserId);

    /**
     * The places of a typed name on the teams of this league that are open become the account's, in the seasons where
     * the account is on no team yet. In the others the name's place only ends, and its games ahead go with it.
     *
     * @return the ids of the open teams the name was on
     */
    Set<Long> passToAccount(Long leagueId, Person typedName, Person account, Instant now);

    /** Takes back {@link #passToAccount} for the name, on the teams that are open. The account stays where it is. */
    void returnToTypedName(Person typedName);

    void endCaptaincy(LeagueTeamPlayer captain, Long actorUserId);
}
