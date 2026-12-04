package com.wilton.playground.league.competition.service.dto;

import com.wilton.playground.league.competition.domain.LeagueTeam;
import java.util.List;

public sealed interface CopyTeamsResult {

    record Planned(List<Preview> previews) implements CopyTeamsResult {}

    record Applied(List<LeagueTeam> createdTeams) implements CopyTeamsResult {}

    record Preview(Long sourceTeamId, String name, String color, Long captainUserId, List<Long> rosterPlayerIds) {}
}
