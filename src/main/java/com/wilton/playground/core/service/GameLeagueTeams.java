package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Set;

/** The league teams of a person, archived ones left out, and those of a division. */
public interface GameLeagueTeams {

    Set<Long> captainOfLeagueTeamIds(PlaygroundPrincipal principal);

    /** The teams whose roster the person is on now. A captain who does not play is not on it. */
    Set<Long> playsForLeagueTeamIds(PlaygroundPrincipal principal);

    /** The teams that stand in the division, archived ones among them, because their games stay. */
    Set<Long> leagueTeamIdsOfDivision(Long divisionId);
}
