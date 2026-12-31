package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.PlayerInSeason;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Window;

public interface LeagueTeamService {

    LeagueTeam createTeam(CreateLeagueTeamRequest request, PlaygroundPrincipal principal);

    LeagueTeam updateTeam(UpdateLeagueTeamRequest request, PlaygroundPrincipal principal);

    DeleteLeagueTeamResult deleteTeam(Long teamId, PlaygroundPrincipal principal);

    List<LeagueTeam> copyTeams(Long fromSeasonId, Long toSeasonId, PlaygroundPrincipal principal);

    /** Holds the lock of the team's league and gives its id, for whoever may share the team's link now. */
    Long lockToInvite(Long teamId, PlaygroundPrincipal principal);

    Map<LeagueTeamQuestion, Boolean> can(Set<LeagueTeamQuestion> questions, PlaygroundPrincipal principal);

    Optional<LeagueTeam> findInLeague(Long teamId, Long leagueId);

    Window<LeagueTeam> findBySeason(Long seasonId, Scrollable scrollable);

    List<LeagueTeam> findAllByIds(Collection<Long> ids);

    Map<Long, Long> findLeagueIdByTeamId(Collection<Long> teamIds);

    Map<PlayerInSeason, List<LeagueTeam>> findTeamsOf(Collection<PlayerInSeason> players);
}
