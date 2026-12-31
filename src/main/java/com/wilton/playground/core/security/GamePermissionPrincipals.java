package com.wilton.playground.core.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameCommunityAccessLookup.CommunityAccess;
import com.wilton.playground.core.service.GameLeagueTeams;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Builds the Cerbos principal for {@code game} / {@code game_side} checks. On top of the base
 * principal it attaches {@value #GROUP_MEMBER_IDS} and {@value #GROUP_ADMIN_IDS}, which the
 * {@code game_group_member} / {@code game_group_admin} derived roles match against the game's
 * {@code game_group_id} — giving members of a casual group read access to the group's PRIVATE
 * games and admins manager rights. {@value #LEAGUE_MEMBER_IDS} and {@value #LEAGUE_ADMIN_IDS} are the
 * same for a league, matched against {@code game_league_id}. Principal-side attributes keep
 * query-plan filtering a plain {@code group_id IN (...)} predicate.
 *
 * <p>Checks built with the plain {@link SecurityUtil} principal simply never match the group
 * roles (the policies guard on {@code has(...)}), so call sites opt in where group access matters.
 */
@Component
public class GamePermissionPrincipals {

    public static final String GROUP_MEMBER_IDS = "groupMemberIds";
    public static final String GROUP_ADMIN_IDS = "groupAdminIds";

    public static final String LEAGUE_MEMBER_IDS = "leagueMemberIds";
    public static final String LEAGUE_ADMIN_IDS = "leagueAdminIds";
    public static final String LEAGUE_SCOREKEEPER_IDS = "leagueScorekeeperIds";

    public static final String CAPTAIN_OF_LEAGUE_TEAM_IDS = "captainOfLeagueTeamIds";
    public static final String PLAYS_FOR_LEAGUE_TEAM_IDS = "playsForLeagueTeamIds";

    private final GameCommunityAccessLookup communityAccessLookup;
    private final GameLeagueTeams gameLeagueTeams;

    @Autowired
    public GamePermissionPrincipals(GameCommunityAccessLookup communityAccessLookup, GameLeagueTeams gameLeagueTeams) {
        this.communityAccessLookup = communityAccessLookup;
        this.gameLeagueTeams = gameLeagueTeams;
    }

    public PermissionPrincipal buildWithLeagueTeams(PlaygroundPrincipal principal) {
        PermissionPrincipal base = build(principal);
        if (principal == null) {
            return base;
        }
        Map<String, PermissionAttribute> attributes = new HashMap<>(base.getAttributes());
        attributes.put(CAPTAIN_OF_LEAGUE_TEAM_IDS, toIdList(gameLeagueTeams.captainOfLeagueTeamIds(principal)));
        attributes.put(PLAYS_FOR_LEAGUE_TEAM_IDS, toIdList(gameLeagueTeams.playsForLeagueTeamIds(principal)));
        return with(attributes, base);
    }

    public PermissionPrincipal build(PlaygroundPrincipal principal) {
        PermissionPrincipal base = SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);
        if (principal == null) {
            return base;
        }
        CommunityAccess access = communityAccessLookup.load(principal);

        Map<String, PermissionAttribute> attributes = new HashMap<>(base.getAttributes());
        attributes.put(GROUP_MEMBER_IDS, toIdList(access.memberGroupIds()));
        attributes.put(GROUP_ADMIN_IDS, toIdList(access.adminGroupIds()));
        attributes.put(LEAGUE_MEMBER_IDS, toIdList(access.memberLeagueIds()));
        attributes.put(LEAGUE_ADMIN_IDS, toIdList(access.adminLeagueIds()));
        attributes.put(LEAGUE_SCOREKEEPER_IDS, toIdList(access.scorekeeperLeagueIds()));
        return with(attributes, base);
    }

    private static PermissionPrincipal with(Map<String, PermissionAttribute> attributes, PermissionPrincipal base) {
        return PermissionPrincipal.builder()
                .id(base.getId())
                .roles(base.getRoles())
                .attributes(attributes)
                .build();
    }

    private static PermissionAttribute toIdList(Set<Long> ids) {
        return PermissionAttribute.listValue(ids.stream()
                .map(id -> PermissionAttribute.stringValue(id.toString()))
                .toList());
    }
}
