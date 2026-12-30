package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.GroupAction;
import com.wilton.playground.league.shared.service.LeagueAction;
import com.wilton.playground.league.shared.service.MemberQuestion;
import com.wilton.playground.league.shared.service.OrganizationAction;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.Rule;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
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
    private final LeaguePermissionContext permissionContext;

    @Autowired
    CommunityActionsImpl(
            CommunityRepository communityRepository,
            MembershipRepository membershipRepository,
            LeaguePermissionContext permissionContext) {
        this.communityRepository = communityRepository;
        this.membershipRepository = membershipRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        return answer(questions, principal == null ? Map.of() : possibleOnCommunities(questions, principal), principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<MemberQuestion, Boolean> canOnMembers(Set<MemberQuestion> questions, PlaygroundPrincipal principal) {
        return answer(questions, principal == null ? Map.of() : possibleOnMembers(questions), principal);
    }

    private Map<CommunityQuestion, PermissionActionsOnResource> possibleOnCommunities(
            Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Community> communities = communities(questions.stream().map(CommunityQuestion::communityId));
        Set<Long> toLeave = questions.stream()
                .filter(question -> CommunityRules.ruleFor(question.action()) == CommunityRules.LEAVE)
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
            Rule<CommunityState> rule = CommunityRules.ruleFor(question.action());
            if (rule.possibleNow().test(state)) {
                PermissionResource resource =
                        switch (question.action()) {
                            case LeagueAction.UPDATE, GroupAction.UPDATE, OrganizationAction.UPDATE ->
                                permissionContext.communityResource(community);
                            case LeagueAction.ADD_MEMBER, GroupAction.ADD_MEMBER ->
                                LeaguePermissionContext.membershipResource(community.getId(), null, null);
                            case LeagueAction.LEAVE, GroupAction.LEAVE, OrganizationAction.LEAVE ->
                                LeaguePermissionContext.membershipResource(membership);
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
            Rule<MemberState> rule = CommunityRules.OF_A_MEMBER.get(question.action());
            if (rule.possibleNow().test(state)) {
                requests.put(
                        question,
                        new PermissionActionsOnResource(
                                LeaguePermissionContext.membershipResource(member), rule.policyActions()));
            }
        }
        return requests;
    }

    private <Q> Map<Q, Boolean> answer(
            Set<Q> questions, Map<Q, PermissionActionsOnResource> requests, PlaygroundPrincipal principal) {
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers =
                permissionContext.isAllowedMany(principal, List.copyOf(requests.values()));
        return questions.stream()
                .collect(Collectors.toMap(
                        Function.identity(), question -> isPermitted(requests.get(question), answers)));
    }

    private static boolean isPermitted(
            PermissionActionsOnResource request,
            Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers) {
        if (request == null) {
            return false;
        }
        Map<PlaygroundResourceAction, Boolean> answer = answers.getOrDefault(request.getResource(), Map.of());
        return request.getResourceActions().stream().allMatch(action -> answer.getOrDefault(action, false));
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
