package com.wilton.playground.league.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.core.service.GameCommunityAccessLookup;
import com.wilton.playground.core.service.GameGroupMembers;
import com.wilton.playground.core.service.GameLeagueTeams;
import com.wilton.playground.core.service.GameParentAdmins;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.LeagueTeamRepository;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityAccountRow;
import com.wilton.playground.league.shared.repository.CommunityRoleRow;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class LeaguePrincipalAttributeContributor
        implements LeaguePrincipalAttributes,
                GameCommunityAccessLookup,
                GameLeagueTeams,
                GameParentAdmins,
                GameGroupMembers {

    private final MembershipRepository membershipRepository;
    private final LeagueTeamRepository leagueTeamRepository;
    private final LeagueTeamPlayerRepository teamPlayerRepository;

    @Autowired
    public LeaguePrincipalAttributeContributor(
            MembershipRepository membershipRepository,
            LeagueTeamRepository leagueTeamRepository,
            LeagueTeamPlayerRepository teamPlayerRepository) {
        this.membershipRepository = membershipRepository;
        this.leagueTeamRepository = leagueTeamRepository;
        this.teamPlayerRepository = teamPlayerRepository;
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
                case LEAGUE ->
                    leagueRoles.merge(
                            row.getCommunityId(),
                            row.getRole(),
                            (one, other) -> one == MembershipRole.ADMIN ? one : other);
                case GROUP -> groupRoles.put(row.getCommunityId(), row.getRole());
                case ORGANIZATION -> organizationIds.add(row.getCommunityId());
            }
        }
        return new CommunityRoles(leagueRoles, groupRoles, organizationIds);
    }

    @Override
    public Set<Long> captainOfLeagueTeamIds(PlaygroundPrincipal principal) {
        return principal.getAttribute(
                ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS, () -> teamPlayerRepository.findTeamIdsWhereCaptain(principal.id()));
    }

    @Override
    public Set<Long> playsForLeagueTeamIds(PlaygroundPrincipal principal) {
        return principal.getAttribute(
                ATTR_PLAYS_FOR_LEAGUE_TEAM_IDS, () -> teamPlayerRepository.findTeamIdsWherePlayer(principal.id()));
    }

    @Override
    public Set<Long> leagueTeamIdsOfDivision(Long divisionId) {
        return leagueTeamRepository.findIdsByDivisionId(divisionId);
    }

    @Override
    public CommunityAccess load(PlaygroundPrincipal principal) {
        CommunityRoles roles = communityRoles(principal);
        return new CommunityAccess(
                roles.groupRoles().keySet(),
                roles.groupIds(MembershipRole.ADMIN),
                roles.leagueRoles().keySet(),
                roles.leagueIds(MembershipRole.ADMIN),
                roles.leagueIds(MembershipRole.SCOREKEEPER));
    }

    @Override
    public Map<Long, Set<Long>> accountIdsByGroupId(Set<Long> groupIds) {
        return membershipRepository.findAccountRowsByCommunityIdIn(groupIds).stream()
                .collect(Collectors.groupingBy(
                        CommunityAccountRow::getCommunityId,
                        Collectors.mapping(CommunityAccountRow::getUserId, Collectors.toSet())));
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
