package com.wilton.playground.league.security;

import com.wilton.playground.core.service.GameGroupAccessLookup;
import com.wilton.playground.core.service.GameLeagueAccessLookup;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.casual.repository.GroupMembershipRepository;
import com.wilton.playground.league.casual.repository.GroupRoleRow;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueRoleRow;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class LeaguePrincipalAttributeContributor
        implements LeaguePrincipalAttributes, GameGroupAccessLookup, GameLeagueAccessLookup, GameParentAdmins {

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
        return organizationAdminRepository.findOrganizationIdsByUserId(userId);
    }

    @Override
    public Map<Long, LeagueRole> loadLeagueRoles(Long userId) {
        Map<Long, LeagueRole> roles = new HashMap<>();
        for (LeagueRoleRow row : leagueMembershipRepository.findRoleRowsByUserId(userId)) {
            roles.put(row.getLeagueId(), row.getRole());
        }
        return roles;
    }

    @Override
    public Map<Long, GroupRole> loadGroupRoles(Long userId) {
        Map<Long, GroupRole> roles = new HashMap<>();
        for (GroupRoleRow row : groupMembershipRepository.findRoleRowsByUserId(userId)) {
            roles.put(row.getGroupId(), row.getRole());
        }
        return roles;
    }

    @Override
    public Set<Long> loadCaptainOfLeagueTeamIds(Long userId) {
        return new HashSet<>(leagueTeamRepository.findIdsWhereCaptain(userId));
    }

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
            adminLeagueIds.addAll(leagueRepository.findIdsByOrganizationIdIn(orgAdminIds));
        }
        return adminLeagueIds;
    }

    @Override
    public Set<Long> adminIds(Long leagueId, Long groupId) {
        Set<Long> adminIds = new HashSet<>();
        if (leagueId != null) {
            leagueMembershipRepository
                    .findByLeagueIdAndRoleAndDepartedAtIsNull(leagueId, LeagueRole.ADMIN)
                    .forEach(membership -> adminIds.add(membership.getUserId()));
            leagueRepository
                    .findById(leagueId)
                    .map(League::getOrganizationId)
                    .ifPresent(organizationId -> organizationAdminRepository
                            .findByOrganizationIdAndDepartedAtIsNull(organizationId)
                            .forEach(admin -> adminIds.add(admin.getUserId())));
        }
        if (groupId != null) {
            groupMembershipRepository
                    .findByGroupIdAndRoleAndDepartedAtIsNull(groupId, GroupRole.ADMIN)
                    .forEach(membership -> adminIds.add(membership.getUserId()));
        }
        return adminIds;
    }
}
