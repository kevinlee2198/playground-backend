package com.wilton.playground.core.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Set;

/** The league teams of a person, archived ones left out. Remembered on the principal, so a second question reads nothing. */
public interface GameLeagueTeams {

    Set<Long> captainOfLeagueTeamIds(PlaygroundPrincipal principal);

    /** The teams whose roster the person is on now. A captain who does not play is not on it. */
    Set<Long> playsForLeagueTeamIds(PlaygroundPrincipal principal);
}
