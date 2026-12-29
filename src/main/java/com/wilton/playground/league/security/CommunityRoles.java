package com.wilton.playground.league.security;

import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** What one account is in the communities it belongs to. An organization has administrators only. */
public record CommunityRoles(
        Map<Long, MembershipRole> leagueRoles, Map<Long, MembershipRole> groupRoles, Set<Long> organizationIds) {

    public static final CommunityRoles NONE = new CommunityRoles(Map.of(), Map.of(), Set.of());

    public CommunityRoles {
        leagueRoles = Map.copyOf(leagueRoles);
        groupRoles = Map.copyOf(groupRoles);
        organizationIds = Set.copyOf(organizationIds);
    }

    public Set<Long> leagueIds(MembershipRole role) {
        return idsWith(role, leagueRoles);
    }

    public Set<Long> groupIds(MembershipRole role) {
        return idsWith(role, groupRoles);
    }

    private static Set<Long> idsWith(MembershipRole role, Map<Long, MembershipRole> roles) {
        return roles.entrySet().stream()
                .filter(entry -> entry.getValue() == role)
                .map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }
}
