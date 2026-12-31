package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import com.wilton.playground.league.competition.service.dto.NumberInLeague;
import com.wilton.playground.league.competition.service.dto.PersonOnSide;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public interface LeagueTeamPlayerService {

    LeagueTeamPlayer addPlayer(AddTeamPlayerRequest request, PlaygroundPrincipal principal);

    /**
     * Puts the account in the league and on the team, as captain while it has none, without asking whether it may.
     * Refused for who is on another team of the season.
     */
    LeagueTeam joinUnchecked(Long teamId, boolean asCaptain, PlaygroundPrincipal principal);

    void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal);

    LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal);

    LeagueTeam makeCaptain(Long teamPlayerId, PlaygroundPrincipal principal);

    LeagueTeam endCaptaincy(Long teamPlayerId, PlaygroundPrincipal principal);

    /**
     * Leaves the person captain of no team, whichever of their names they are on it by; their places stay. Each league
     * in a transaction of its own.
     */
    void endCaptaincies(Long personId);

    LeagueTeamPlayer changeNumber(Long teamPlayerId, String number, PlaygroundPrincipal principal);

    Map<LeagueTeamPlayerQuestion, Boolean> can(Set<LeagueTeamPlayerQuestion> questions, PlaygroundPrincipal principal);

    Map<Long, List<LeagueTeamPlayer>> findPlayers(Collection<Long> teamIds);

    /** Also those who are no longer on their team. */
    Map<Long, LeagueTeamPlayer> findAllByIds(Collection<Long> teamPlayerIds);

    Map<Long, LeagueTeamPlayer> findCaptains(Collection<Long> teamIds);

    /** The other team of the season that keeps the account from joining this one. */
    Optional<LeagueTeam> findTeamInTheWay(LeagueTeam team, Long userId);

    /** From the latest stay of each on the league team their side was made from. Who was never on it has no entry. */
    Map<PersonOnSide, NumberInLeague> findNumbers(Collection<PersonOnSide> persons);
}
