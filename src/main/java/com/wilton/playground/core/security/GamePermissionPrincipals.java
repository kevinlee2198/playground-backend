package com.wilton.playground.core.security;

import com.wilton.playground.common.security.BlockedUserContext;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.core.service.GameGroupAccessLookup;
import com.wilton.playground.core.service.GameGroupAccessLookup.GroupAccess;
import com.wilton.playground.core.service.GameLeagueAccessLookup;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Builds the Cerbos principal for {@code game} / {@code team-instance} checks. On top of the base
 * principal it attaches {@value #GROUP_MEMBER_IDS} and {@value #GROUP_ADMIN_IDS}, which the
 * {@code game_group_member} / {@code game_group_admin} derived roles match against the game's
 * {@code game_group_id} — giving members of a casual group read access to the group's PRIVATE
 * games and admins manager rights (PR 9 spec §2.4). It also attaches {@value #LEAGUE_ADMIN_IDS}
 * (leagues the user administers) and the people the user is in a block with. Principal-side
 * attributes keep query-plan filtering a plain {@code group_id IN (...)} predicate.
 *
 * <p>Checks built with the plain {@link SecurityUtil} principal simply never match the group
 * roles (the policies guard on {@code has(...)}), so call sites opt in where group access matters.
 */
@Component
public class GamePermissionPrincipals {

    public static final String GROUP_MEMBER_IDS = "groupMemberIds";
    public static final String GROUP_ADMIN_IDS = "groupAdminIds";

    public static final String LEAGUE_ADMIN_IDS = "leagueAdminIds";

    private static final String GROUP_ACCESS_ATTRIBUTE = "core.gameGroupAccess";
    private static final String LEAGUE_ACCESS_ATTRIBUTE = "core.gameLeagueAccess";

    private final GameGroupAccessLookup groupAccessLookup;
    private final GameLeagueAccessLookup leagueAccessLookup;
    private final BlockedUserContext.Factory blockedUserContextFactory;

    @Autowired
    public GamePermissionPrincipals(
            GameGroupAccessLookup groupAccessLookup,
            GameLeagueAccessLookup leagueAccessLookup,
            BlockedUserContext.Factory blockedUserContextFactory) {
        this.groupAccessLookup = groupAccessLookup;
        this.leagueAccessLookup = leagueAccessLookup;
        this.blockedUserContextFactory = blockedUserContextFactory;
    }

    public PermissionPrincipal build(PlaygroundPrincipal principal) {
        PermissionPrincipal base =
                SecurityUtil.buildPrincipalWithBlockedIds(principal, blockedUserContextFactory.forPrincipal(principal));
        if (SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return base;
        }
        GroupAccess access =
                principal.getAttribute(GROUP_ACCESS_ATTRIBUTE, () -> groupAccessLookup.load(principal.id()));
        Set<Long> leagueAdminIds = principal.getAttribute(
                LEAGUE_ACCESS_ATTRIBUTE, () -> leagueAccessLookup.loadAdminLeagueIds(principal.id()));

        Map<String, PermissionAttribute> attributes = new HashMap<>(base.getAttributes());
        attributes.put(GROUP_MEMBER_IDS, toIdList(access.memberGroupIds()));
        attributes.put(GROUP_ADMIN_IDS, toIdList(access.adminGroupIds()));
        attributes.put(LEAGUE_ADMIN_IDS, toIdList(leagueAdminIds));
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
