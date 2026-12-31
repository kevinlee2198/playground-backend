package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.league.competition.repository.LeagueTeamPlayerRepository;
import com.wilton.playground.league.competition.repository.TeamOfPlayerRow;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.MemberQuestion;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberState;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collector;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommunityActionsImpl implements CommunityActions {

    private final CommunityRepository communityRepository;
    private final MembershipRepository membershipRepository;
    private final LeagueTeamPlayerRepository teamPlayerRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    CommunityActionsImpl(
            CommunityRepository communityRepository,
            MembershipRepository membershipRepository,
            LeagueTeamPlayerRepository teamPlayerRepository,
            LeaguePermissionContext permissionContext) {
        this.communityRepository = communityRepository;
        this.membershipRepository = membershipRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(
                questions, principal == null ? Map.of() : possibleOnCommunities(questions, principal), principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<MemberQuestion, Boolean> canOnMembers(Set<MemberQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(
                questions, principal == null ? Map.of() : possibleOnMembers(questions), principal);
    }

    private Map<CommunityQuestion, PermissionActionsOnResource> possibleOnCommunities(
            Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Community> communities = communities(questions.stream().map(CommunityQuestion::communityId));
        Set<Long> toLeave = questions.stream()
                .filter(question -> CommunityRules.ruleFor(question.action()) == CommunityRule.LEAVE)
                .map(CommunityQuestion::communityId)
                .collect(Collectors.toSet());
        Map<Long, Membership> own = toLeave.isEmpty()
                ? Map.of()
                : membershipRepository
                        .findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(toLeave, principal.id())
                        .stream()
                        .collect(byId(Membership::getCommunityId));
        Set<Long> withOneAdmin = withOneAdmin(own.values());

        Map<CommunityQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (CommunityQuestion question : questions) {
            Community community = communities.get(question.communityId());
            if (community == null) {
                continue;
            }
            Membership membership = own.get(question.communityId());
            CommunityState state = new CommunityState(
                    community.isArchived(), membership != null, isTheOnlyAdmin(membership, withOneAdmin));
            CommunityRule rule = CommunityRules.ruleFor(question.action());
            if (rule.possibleNow().test(state)) {
                PermissionResource resource =
                        switch (rule) {
                            case UPDATE -> permissionContext.communityResource(community);
                            case ADD_MEMBER ->
                                LeaguePermissionContext.membershipResource(community.getId(), null, null);
                            case INVITE ->
                                LeaguePermissionContext.resourceIn(community.getId(), ResourceKinds.INVITATION, null);
                            case LEAVE -> LeaguePermissionContext.membershipResource(membership);
                        };
                requests.put(question, new PermissionActionsOnResource(resource, rule.policyActions()));
            }
        }
        return requests;
    }

    private Map<MemberQuestion, PermissionActionsOnResource> possibleOnMembers(Set<MemberQuestion> questions) {
        Map<Long, Membership> members = membershipRepository
                .findByIdInAndEndedAtIsNull(
                        questions.stream().map(MemberQuestion::memberId).collect(Collectors.toSet()))
                .stream()
                .collect(byId(Membership::getId));
        Map<Long, Community> communities = communities(members.values().stream().map(Membership::getCommunityId));
        Set<Long> withOneAdmin = withOneAdmin(members.values());
        Map<Long, Set<Long>> teamIds = teamsOfTypedNames(members.values());

        Map<MemberQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (MemberQuestion question : questions) {
            Membership member = members.get(question.memberId());
            if (member == null) {
                continue;
            }
            Community community = communities.get(member.getCommunityId());
            MemberState state = new MemberState(
                    community.getKind(),
                    community.isArchived(),
                    member.getUserId() != null,
                    isTheOnlyAdmin(member, withOneAdmin));
            MemberRule rule = CommunityRules.MEMBER_RULES.get(question.action());
            if (rule.possibleNow().test(state)) {
                requests.put(
                        question,
                        new PermissionActionsOnResource(
                                LeaguePermissionContext.membershipResource(
                                        member,
                                        teamIds.getOrDefault(member.getPerson().getId(), Set.of())),
                                rule.policyActions()));
            }
        }
        return requests;
    }

    private Map<Long, Set<Long>> teamsOfTypedNames(Collection<Membership> members) {
        Set<Long> personIds = members.stream()
                .filter(member -> member.getUserId() == null)
                .map(member -> member.getPerson().getId())
                .collect(Collectors.toSet());
        return personIds.isEmpty()
                ? Map.of()
                : teamPlayerRepository.findTeamsOfPlayers(personIds).stream()
                        .collect(Collectors.groupingBy(
                                TeamOfPlayerRow::getPersonId,
                                Collectors.mapping(row -> row.getTeam().getId(), Collectors.toSet())));
    }

    private Set<Long> withOneAdmin(Collection<Membership> memberships) {
        Set<Long> administered = memberships.stream()
                .filter(membership -> membership.getRole() == MembershipRole.ADMIN)
                .map(Membership::getCommunityId)
                .collect(Collectors.toSet());
        return administered.isEmpty() ? Set.of() : membershipRepository.findCommunityIdsWithOneAdmin(administered);
    }

    private static boolean isTheOnlyAdmin(Membership membership, Set<Long> withOneAdmin) {
        return membership != null
                && membership.getRole() == MembershipRole.ADMIN
                && withOneAdmin.contains(membership.getCommunityId());
    }

    private Map<Long, Community> communities(Stream<Long> ids) {
        return communityRepository.findAllById(ids.collect(Collectors.toSet())).stream()
                .collect(byId(Community::getId));
    }

    private static <T> Collector<T, ?, Map<Long, T>> byId(Function<T, Long> id) {
        return Collectors.toMap(id, Function.identity());
    }
}
