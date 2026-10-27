package com.wilton.playground.league.security;

import com.wilton.playground.core.service.GameGroupAccessLookup;
import com.wilton.playground.core.service.GameLeagueAccessLookup;
import com.wilton.playground.league.casual.domain.GroupMembership;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Default {@link LeaguePrincipalAttributes} implementation backed by the league/casual
 * repositories. Loaders are invoked on demand by callers (typically a Cerbos facade) via
 * {@link com.wilton.playground.common.security.PlaygroundPrincipal#getAttribute} so each loader
 * runs at most once per request.
 */
@Component
public class LeaguePrincipalAttributeContributor
        implements LeaguePrincipalAttributes, GameGroupAccessLookup, GameLeagueAccessLookup {

    private final OrganizationAdminRepository organizationAdminRepository;
    private final LeagueMembershipRepository leagueMembershipRepository;
    private final GroupMembershipRepository groupMembershipRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueRepository leagueRepository;

    @Autowired
    public LeaguePrincipalAttributeContributor(
            OrganizationAdminRepository organizationAdminRepository,
            LeagueMembershipRepository leagueMembershipRepository,
            GroupMembershipRepository groupMembershipRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeagueRepository leagueRepository) {
        this.leagueRepository = leagueRepository;
        this.organizationAdminRepository = organizationAdminRepository;
        this.leagueMembershipRepository = leagueMembershipRepository;
        this.groupMembershipRepository = groupMembershipRepository;
        this.leagueTeamRepository = leagueTeamRepository;
    }

    @Override
    public Set<Long> loadOrgAdminIds(Long userId) {
        return organizationAdminRepository.findByUserIdAndDepartedAtIsNull(userId).stream()
                .map(OrganizationAdmin::getOrganizationId)
                .collect(Collectors.toCollection(HashSet::new));
    }

    @Override
    public Map<Long, LeagueRole> loadLeagueRoles(Long userId) {
        List<LeagueMembership> memberships = leagueMembershipRepository.findByUserIdAndDepartedAtIsNull(userId);
        Map<Long, LeagueRole> roles = new HashMap<>();
        for (LeagueMembership membership : memberships) {
            roles.put(membership.getLeagueId(), membership.getRole());
        }
        return roles;
    }

    @Override
    public Map<Long, GroupRole> loadGroupRoles(Long userId) {
        List<GroupMembership> memberships = groupMembershipRepository.findByUserIdAndDepartedAtIsNull(userId);
        Map<Long, GroupRole> roles = new HashMap<>();
        for (GroupMembership membership : memberships) {
            roles.put(membership.getGroupId(), membership.getRole());
        }
        return roles;
    }

    @Override
    public Set<Long> loadCaptainOfLeagueTeamIds(Long userId) {
        return new HashSet<>(leagueTeamRepository.findIdsWhereCaptain(userId));
    }

    /** {@link GameGroupAccessLookup} — group access for core's group-aware game authorization. */
    @Override
    public GroupAccess load(Long userId) {
        Map<Long, GroupRole> roles = loadGroupRoles(userId);
        Set<Long> adminGroupIds = new HashSet<>();
        roles.forEach((groupId, role) -> {
            if (role == GroupRole.ADMIN) {
                adminGroupIds.add(groupId);
            }
        });
        return new GroupAccess(roles.keySet(), adminGroupIds);
    }

    /**
     * {@link GameLeagueAccessLookup} — leagues the user administers, mirroring the {@code
     * league_admin} derived role: active ADMIN membership, or active admin of the owning
     * organization. Archived leagues are deliberately not filtered, as in the derived role.
     */
    @Override
    public Set<Long> loadAdminLeagueIds(Long userId) {
        Set<Long> adminLeagueIds = new HashSet<>();
        loadLeagueRoles(userId).forEach((leagueId, role) -> {
            if (role == LeagueRole.ADMIN) {
                adminLeagueIds.add(leagueId);
            }
        });
        Set<Long> orgAdminIds = loadOrgAdminIds(userId);
        if (!orgAdminIds.isEmpty()) {
            leagueRepository.findByOrganizationIdIn(orgAdminIds).forEach(league -> adminLeagueIds.add(league.getId()));
        }
        return adminLeagueIds;
    }
}
