package com.wilton.playground.core.service;

import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface TeamRosterChanges {

    /** Everybody's times on these league teams, without those that ended before {@code since}, in the order of joining. */
    List<TimeOnTeam> since(Collection<Long> leagueTeamIds, Instant since);

    /** {@code endedAt} is null for somebody who is on the team now. */
    record TimeOnTeam(Long leagueTeamId, Person person, Instant joinedAt, Instant endedAt) {

        public boolean isNowOn(Long otherLeagueTeamId) {
            return endedAt == null && leagueTeamId.equals(otherLeagueTeamId);
        }
    }
}
