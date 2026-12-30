package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.Action;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunityRepository;
import com.wilton.playground.league.shared.repository.MembershipRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.MemberQuestion;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommunityActionsImpl implements CommunityActions {

    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final OrganizationRepository organizationRepository;
    private final CommunityRepository communityRepository;
    private final MembershipRepository membershipRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    CommunityActionsImpl(
            LeagueRepository leagueRepository,
            GroupRepository groupRepository,
            OrganizationRepository organizationRepository,
            CommunityRepository communityRepository,
            MembershipRepository membershipRepository,
            LeaguePermissionContext permissionContext) {
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
        this.organizationRepository = organizationRepository;
        this.communityRepository = communityRepository;
        this.membershipRepository = membershipRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        Map<CommunityQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        if (principal != null) {
            questions.stream()
                    .collect(Collectors.groupingBy(CommunityQuestion::kind))
                    .forEach((kind, about) -> requests.putAll(possibleOnCommunities(kind, about, principal)));
        }
        return answer(questions, requests, principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<MemberQuestion, Boolean> canOnMembers(Set<MemberQuestion> questions, PlaygroundPrincipal principal) {
        return answer(questions, principal == null ? Map.of() : possibleOnMembers(questions), principal);
    }

    private Map<CommunityQuestion, PermissionActionsOnResource> possibleOnCommunities(
            CommunityKind kind, List<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Community> communities =
                communities(kind, idsOf(questions)).stream().collect(byId(Community::getId));
        Set<Long> toLeave = idsOf(questions.stream()
                .filter(question -> question.action() == Action.LEAVE)
                .toList());
        Map<Long, Membership> own = toLeave.isEmpty()
                ? Map.of()
                : membershipRepository
                        .findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(toLeave, principal.id())
                        .stream()
                        .collect(byId(Membership::getCommunityId));
        Set<Long> withOneAdmin = withOneAdmin(own.values());

        Map<CommunityQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (CommunityQuestion question : questions) {
            Community community = communities.get(question.id());
            if (community == null) {
                continue;
            }
            Membership membership = own.get(question.id());
            CommunityState state = new CommunityState(
                    community.isArchived(), membership != null, isTheOnlyAdmin(membership, withOneAdmin));
            Rule<CommunityState> rule = CommunityRules.OF_A_COMMUNITY.get(question.action());
            if (rule.possibleNow().test(state)) {
                PermissionResource resource = question.action() == Action.LEAVE
                        ? LeaguePermissionContext.membershipResource(membership)
                        : resourceOf(community);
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
        Map<Long, Community> communities = communityRepository
                .findAllById(members.values().stream()
                        .map(Membership::getCommunityId)
                        .collect(Collectors.toSet()))
                .stream()
                .collect(byId(Community::getId));
        Set<Long> withOneAdmin = withOneAdmin(members.values());

        Map<MemberQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (MemberQuestion question : questions) {
            Membership member = members.get(question.memberId());
            if (member == null) {
                continue;
            }
            MemberState state = new MemberState(
                    communities.get(member.getCommunityId()).getKind(),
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

    private List<? extends Community> communities(CommunityKind kind, Set<Long> ids) {
        return switch (kind) {
            case LEAGUE -> leagueRepository.findAllById(ids);
            case GROUP -> groupRepository.findAllById(ids);
            case ORGANIZATION -> organizationRepository.findAllById(ids);
        };
    }

    private PermissionResource resourceOf(Community community) {
        return switch (community.getKind()) {
            case LEAGUE -> permissionContext.leagueResource((League) community);
            case GROUP -> LeaguePermissionContext.groupResource(community.getId());
            case ORGANIZATION -> LeaguePermissionContext.organizationResource(community.getId());
        };
    }

    private static Set<Long> idsOf(Collection<CommunityQuestion> questions) {
        return questions.stream().map(CommunityQuestion::id).collect(Collectors.toSet());
    }

    private static <T> Collector<T, ?, Map<Long, T>> byId(Function<T, Long> id) {
        return Collectors.toMap(id, Function.identity());
    }
}
