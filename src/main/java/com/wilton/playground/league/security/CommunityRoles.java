package com.wilton.playground.league.security;

import com.wilton.playground.league.shared.domain.MembershipRole;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record CommunityRoles(
        Map<Long, MembershipRole> leagueRoles, Map<Long, MembershipRole> groupRoles, Set<Long> organizationIds) {

    public static final CommunityRoles NONE = new CommunityRoles(Map.of(), Map.of(), Set.of());

    public CommunityRoles {
        leagueRoles = Map.copyOf(leagueRoles);
        groupRoles = Map.copyOf(groupRoles);
        organizationIds = Set.copyOf(organizationIds);
    }

    public Map<Long, MembershipRole> byCommunityId() {
        Map<Long, MembershipRole> roles = new HashMap<>(leagueRoles);
        roles.putAll(groupRoles);
        organizationIds.forEach(id -> roles.put(id, MembershipRole.ADMIN));
        return roles;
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
