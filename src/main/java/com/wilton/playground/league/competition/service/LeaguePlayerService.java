package com.wilton.playground.league.competition.service;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.league.competition.domain.LeagueTeamRoster;
import com.wilton.playground.league.competition.service.dto.SwapLeagueTeamPlayerResult;

public interface LeaguePlayerService {

    LeagueTeamRoster addPlayerToTeam(Long teamId, Long memberId, PlaygroundPrincipal principal);

    LeagueTeamRoster removePlayerFromTeam(Long teamId, Long memberId, PlaygroundPrincipal principal);

    SwapLeagueTeamPlayerResult swapTeamPlayer(
            Long teamId, Long fromMemberId, Long toMemberId, PlaygroundPrincipal principal);
}
