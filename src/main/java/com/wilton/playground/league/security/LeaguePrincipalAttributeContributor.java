package com.wilton.playground.league.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRoleRow;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class LeaguePrincipalAttributeContributor
        implements LeaguePrincipalAttributes, GameCommunityAccessLookup, GameParentAdmins {

    private final MembershipRepository membershipRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueRepository leagueRepository;

    @Autowired
    public LeaguePrincipalAttributeContributor(
            MembershipRepository membershipRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeagueRepository leagueRepository) {
        this.membershipRepository = membershipRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.leagueRepository = leagueRepository;
    }

    @Override
    public CommunityRoles communityRoles(PlaygroundPrincipal principal) {
        return principal.getAttribute(ATTR_COMMUNITY_ROLES, () -> loadRoles(principal.id()));
    }

    private CommunityRoles loadRoles(Long userId) {
        Map<Long, MembershipRole> leagueRoles = new HashMap<>();
        Map<Long, MembershipRole> groupRoles = new HashMap<>();
        Set<Long> organizationIds = new HashSet<>();
        for (CommunityRoleRow row : membershipRepository.findRoleRowsByUserId(userId)) {
            switch (row.getKind()) {
                case LEAGUE -> leagueRoles.put(row.getCommunityId(), row.getRole());
                case GROUP -> groupRoles.put(row.getCommunityId(), row.getRole());
                case ORGANIZATION -> organizationIds.add(row.getCommunityId());
            }
        }
        return new CommunityRoles(leagueRoles, groupRoles, organizationIds);
    }

    @Override
    public Set<Long> loadCaptainOfLeagueTeamIds(Long userId) {
        return new HashSet<>(leagueTeamRepository.findIdsWhereCaptain(userId));
    }

    @Override
    public CommunityAccess load(PlaygroundPrincipal principal) {
        CommunityRoles roles = communityRoles(principal);
        Set<Long> adminLeagueIds = new HashSet<>(roles.leagueIds(MembershipRole.ADMIN));
        if (!roles.organizationIds().isEmpty()) {
            adminLeagueIds.addAll(principal.getAttribute(
                    ATTR_LEAGUES_OF_OWN_ORGANIZATIONS,
                    () -> Set.copyOf(leagueRepository.findIdsByOrganizationIdIn(roles.organizationIds()))));
        }
        return new CommunityAccess(roles.groupRoles().keySet(), roles.groupIds(MembershipRole.ADMIN), adminLeagueIds);
    }

    @Override
    public Set<Long> adminIds(Long leagueId, Long groupId) {
        Set<Long> adminIds = new HashSet<>();
        if (leagueId != null) {
            adminIds.addAll(membershipRepository.findUserIdsOfAdmins(leagueId));
        }
        if (groupId != null) {
            adminIds.addAll(membershipRepository.findUserIdsOfAdmins(groupId));
        }
        return adminIds;
    }
}
