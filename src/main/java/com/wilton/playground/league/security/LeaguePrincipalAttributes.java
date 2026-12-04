package com.wilton.playground.league.security;

import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.competition.domain.LeagueRole;
import java.util.Map;
import java.util.Set;

public interface LeaguePrincipalAttributes {

    String ATTR_ORG_ADMIN_IDS = "league.orgAdminIds";

    String ATTR_LEAGUE_ROLES = "league.leagueRoles";
    String ATTR_GROUP_ROLES = "league.groupRoles";
    String ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS = "league.captainOfLeagueTeamIds";

    String ATTR_READABLE_LEAGUES = "league.readableLeagues";

    String ATTR_DEPARTED_VISIBLE_LEAGUES = "league.departedVisibleLeagues";

    String ATTR_LEAGUE_GAME_CAPABILITIES = "league.gameCapabilities";

    Set<Long> loadOrgAdminIds(Long userId);

    Map<Long, LeagueRole> loadLeagueRoles(Long userId);

    Map<Long, GroupRole> loadGroupRoles(Long userId);

    Set<Long> loadCaptainOfLeagueTeamIds(Long userId);
}
