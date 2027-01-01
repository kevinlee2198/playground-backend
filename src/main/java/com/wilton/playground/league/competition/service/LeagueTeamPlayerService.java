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

    LeagueTeam joinUnchecked(Long teamId, boolean asCaptain, PlaygroundPrincipal principal);

    void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal);

    LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal);

    LeagueTeam makeCaptain(Long teamPlayerId, PlaygroundPrincipal principal);

    LeagueTeam endCaptaincy(Long teamPlayerId, PlaygroundPrincipal principal);

    void endCaptaincies(Long personId);

    LeagueTeamPlayer changeNumber(Long teamPlayerId, String number, PlaygroundPrincipal principal);

    Map<LeagueTeamPlayerQuestion, Boolean> can(Set<LeagueTeamPlayerQuestion> questions, PlaygroundPrincipal principal);

    Map<Long, List<LeagueTeamPlayer>> findPlayers(Collection<Long> teamIds);

    Map<Long, LeagueTeamPlayer> findAllByIds(Collection<Long> teamPlayerIds);

    Map<Long, LeagueTeamPlayer> findCaptains(Collection<Long> teamIds);

    /** This team when the account plays for it, otherwise another team of the same season that it plays for. */
    Optional<LeagueTeam> findThisOrAnotherTeamOf(Long userId, LeagueTeam team);

    Map<PersonOnSide, NumberInLeague> findNumbers(Collection<PersonOnSide> persons);
}
