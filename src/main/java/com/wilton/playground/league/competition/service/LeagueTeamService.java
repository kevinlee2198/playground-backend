package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueTeam;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.dto.CopyTeamsRequest;
import com.wilton.playground.league.competition.service.dto.CopyTeamsResult;
import com.wilton.playground.league.competition.service.dto.CreateLeagueTeamRequest;
import com.wilton.playground.league.competition.service.dto.DeleteLeagueTeamResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueTeamRequest;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Window;

public interface LeagueTeamService {

    LeagueTeam createTeam(CreateLeagueTeamRequest request, PlaygroundPrincipal principal);

    LeagueTeam updateTeam(UpdateLeagueTeamRequest request, PlaygroundPrincipal principal);

    LeagueTeam setCaptain(Long teamId, Long captainUserId, PlaygroundPrincipal principal);

    DeleteLeagueTeamResult deleteTeam(Long teamId, PlaygroundPrincipal principal);

    CopyTeamsResult copyTeamsFromPreviousSeason(CopyTeamsRequest request, PlaygroundPrincipal principal);

    LeagueTeam requireById(Long teamId);

    /**
     * {@code League.team(id)}: a team (archived included) in any season of the league; no Cerbos call, the
     * parent league's read gate is inherited.
     */
    Optional<LeagueTeam> findInLeague(Long teamId, Long leagueId);

    Window<LeagueTeam> findBySeason(Long seasonId, Scrollable scrollable);

    /**
     * A team's roster page. Removed entries are included only for viewers allowed to list departed members in the
     * owning league; everyone else gets active entries only (the finder is chosen before paging, so cursors stay
     * contiguous).
     */
    Window<LeagueTeamRoster> findRoster(
            Long teamId, Long seasonId, Scrollable scrollable, PlaygroundPrincipal principal);

    List<LeagueTeam> findAllByIds(Collection<Long> ids);
}
