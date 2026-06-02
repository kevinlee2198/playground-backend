package com.wilton.playground.league.exception;

import com.wilton.playground.common.shared.SportType;
import java.util.Set;

/**
 * Thrown by {@code createScheduledGame} / {@code createScheduledGames} when the target league's
 * sport (SOFTBALL / SWIM) cannot be scheduled via the league API yet — those sports lack
 * {@code *GameMetadata} entities, so {@code League.gameDefaults} is {@code null} and there is no
 * metadata to snapshot onto the Game. Carries the league id, the offending sport, and the set of
 * schedulable sports so the controller can surface a typed {@code LeagueSportNotSchedulableError}.
 */
public class LeagueSportNotSchedulableException extends RuntimeException {

    private final Long leagueId;
    private final SportType sportType;
    private final Set<SportType> supportedSports;

    public LeagueSportNotSchedulableException(Long leagueId, SportType sportType, Set<SportType> supportedSports) {
        super("League " + leagueId + " sport " + sportType + " is not schedulable via the league API");
        this.leagueId = leagueId;
        this.sportType = sportType;
        this.supportedSports = Set.copyOf(supportedSports);
    }

    public Long getLeagueId() {
        return leagueId;
    }

    public SportType getSportType() {
        return sportType;
    }

    public Set<SportType> getSupportedSports() {
        return supportedSports;
    }
}
