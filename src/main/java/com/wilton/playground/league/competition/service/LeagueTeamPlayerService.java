package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.service.dto.AddTeamPlayerRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface LeagueTeamPlayerService {

    LeagueTeamPlayer addPlayer(AddTeamPlayerRequest request, PlaygroundPrincipal principal);

    void removePlayer(Long teamPlayerId, PlaygroundPrincipal principal);

    LeagueTeamPlayer movePlayer(Long teamPlayerId, Long teamId, PlaygroundPrincipal principal);

    LeagueTeam makeCaptain(Long teamPlayerId, PlaygroundPrincipal principal);

    Map<LeagueTeamPlayerQuestion, Boolean> can(Set<LeagueTeamPlayerQuestion> questions, PlaygroundPrincipal principal);

    /** Who is on each team now, in the order in which they came. A team without a player is left out. */
    Map<Long, List<LeagueTeamPlayer>> findPlayers(Collection<Long> teamIds);

    Map<Long, LeagueTeamPlayer> findCaptains(Collection<Long> teamIds);
}
