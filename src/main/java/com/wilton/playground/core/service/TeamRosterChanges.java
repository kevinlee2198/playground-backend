package com.wilton.playground.core.service;

import com.wilton.playground.user.domain.Person;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface TeamRosterChanges {

    /** Everybody's times on these league teams, without those that ended before {@code since}, in the order of joining. */
    List<TimeOnTeam> since(Collection<Long> leagueTeamIds, Instant since);

    /** Whoever left this league after {@code since} and is not in it now. */
    List<Person> leftLeagueSince(Long leagueId, Instant since);

    record TimeOnTeam(Long leagueTeamId, Person person, Instant joinedAt, Instant endedAt) {

        public boolean isNowOn(Long otherLeagueTeamId) {
            return endedAt == null && leagueTeamId.equals(otherLeagueTeamId);
        }
    }
}
