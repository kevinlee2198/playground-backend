package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Set;

/** The league teams of a person, archived ones left out, and those of a division. */
public interface GameLeagueTeams {

    Set<Long> captainOfLeagueTeamIds(PlaygroundPrincipal principal);

    /** The teams the person is on now, those they are captain of among them. */
    Set<Long> playsForLeagueTeamIds(PlaygroundPrincipal principal);

    /** The teams that stand in the division, archived ones among them, because their games stay. */
    Set<Long> leagueTeamIdsOfDivision(Long divisionId);
}
