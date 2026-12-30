package com.wilton.playground.league.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import java.util.Set;

public interface LeaguePrincipalAttributes {

    String ATTR_COMMUNITY_ROLES = "league.communityRoles";
    String ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS = "league.captainOfLeagueTeamIds";
    String ATTR_PLAYS_FOR_LEAGUE_TEAM_IDS = "league.playsForLeagueTeamIds";

    String ATTR_READABLE_LEAGUES = "league.readableLeagues";

    String ATTR_DEPARTED_VISIBLE_LEAGUES = "league.departedVisibleLeagues";

    CommunityRoles communityRoles(PlaygroundPrincipal principal);

    Set<Long> captainOfLeagueTeamIds(PlaygroundPrincipal principal);
}
