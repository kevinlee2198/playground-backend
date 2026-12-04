package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeaguePlayer;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.dto.CreateLeaguePlaceholderPlayerRequest;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;
import com.wilton.playground.league.competition.service.dto.UpdateLeaguePlaceholderPlayerRequest;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Window;

public interface LeaguePlayerService {

    LeaguePlayer createPlaceholder(CreateLeaguePlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    LeaguePlayer updatePlaceholder(UpdateLeaguePlaceholderPlayerRequest request, PlaygroundPrincipal principal);

    void deletePlaceholder(Long playerId, PlaygroundPrincipal principal);

    LeagueTeamRoster addPlayerToTeam(Long teamId, Long playerId, PlaygroundPrincipal principal);

    LeagueTeamRoster removePlayerFromTeam(Long teamId, Long playerId, PlaygroundPrincipal principal);

    SwapLeagueTeamPlayerResult swapTeamPlayer(
            Long teamId, Long fromPlayerId, Long toPlayerId, PlaygroundPrincipal principal);

    LeaguePlayer removePlayer(Long playerId, PlaygroundPrincipal principal);

    LeaguePlayer createOrReactivatePlayer(Long leagueId, Long userId, String displayName);

    LeaguePlayer requireById(Long playerId);

    Window<LeaguePlayer> findByLeague(Long leagueId, Scrollable scrollable);

    List<LeaguePlayer> findAllByIds(Collection<Long> ids);
}
