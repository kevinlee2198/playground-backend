package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.core.service.GamesTogether;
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
import com.wilton.playground.league.shared.service.MemberAction;
import com.wilton.playground.league.shared.service.MemberQuestion;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.MemberState;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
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
    private final GamesTogether gamesTogether;

    @Autowired
    CommunityActionsImpl(
            CommunityRepository communityRepository,
            MembershipRepository membershipRepository,
            LeagueTeamPlayerRepository teamPlayerRepository,
            LeaguePermissionContext permissionContext,
            GamesTogether gamesTogether) {
        this.communityRepository = communityRepository;
        this.membershipRepository = membershipRepository;
        this.teamPlayerRepository = teamPlayerRepository;
        this.permissionContext = permissionContext;
        this.gamesTogether = gamesTogether;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(questions, asked -> possibleOnCommunities(asked, principal), principal);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<MemberQuestion, Boolean> canOnMembers(Set<MemberQuestion> questions, PlaygroundPrincipal principal) {
        return permissionContext.answer(questions, asked -> possibleOnMembers(asked, principal), principal);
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
                            case UPDATE, ADD_GAME -> permissionContext.communityResource(community);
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

    private Map<MemberQuestion, PermissionActionsOnResource> possibleOnMembers(
            Set<MemberQuestion> questions, PlaygroundPrincipal principal) {
        Map<Long, Membership> members = found(
                idsAsked(questions, action -> action != MemberAction.RELEASE),
                membershipRepository::findByIdInAndEndedAtIsNull);
        Map<Long, Membership> takenNames = found(
                idsAsked(questions, action -> action == MemberAction.RELEASE), membershipRepository::findTakenNames);
        Set<Long> whoCanBeTheViewer = whoCanBe(
                principal,
                idsAsked(questions, action -> action == MemberAction.CLAIM).stream()
                        .map(members::get)
                        .filter(member -> member != null && member.getUserId() == null)
                        .toList());
        Map<Long, Community> communities =
                communities(Stream.concat(members.values().stream(), takenNames.values().stream())
                        .map(Membership::getCommunityId));
        Set<Long> withOneAdmin = withOneAdmin(members.values());
        Map<Long, Set<Long>> teamIds = teamsOf(Stream.concat(
                members.values().stream().filter(member -> member.getUserId() == null), takenNames.values().stream()));

        Map<MemberQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (MemberQuestion question : questions) {
            Membership member =
                    (question.action() == MemberAction.RELEASE ? takenNames : members).get(question.memberId());
            if (member == null) {
                continue;
            }
            Community community = communities.get(member.getCommunityId());
            MemberState state = new MemberState(
                    community.getKind(),
                    community.isArchived(),
                    member.getUserId() != null,
                    isTheOnlyAdmin(member, withOneAdmin),
                    whoCanBeTheViewer.contains(member.getId()));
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

    private static Set<Long> idsAsked(Set<MemberQuestion> questions, Predicate<MemberAction> action) {
        return questions.stream()
                .filter(question -> action.test(question.action()))
                .map(MemberQuestion::memberId)
                .collect(Collectors.toSet());
    }

    private static Map<Long, Membership> found(Set<Long> ids, Function<Set<Long>, List<Membership>> finder) {
        return ids.isEmpty() ? Map.of() : finder.apply(ids).stream().collect(byId(Membership::getId));
    }

    private Set<Long> whoCanBe(PlaygroundPrincipal principal, Collection<Membership> typedNames) {
        if (typedNames.isEmpty()) {
            return Set.of();
        }
        Set<Long> ownCommunityIds = membershipRepository
                .findByCommunityIdInAndPerson_UserIdAndEndedAtIsNull(
                        typedNames.stream().map(Membership::getCommunityId).collect(Collectors.toSet()), principal.id())
                .stream()
                .map(Membership::getCommunityId)
                .collect(Collectors.toSet());
        List<Membership> besideTheViewer = typedNames.stream()
                .filter(name -> ownCommunityIds.contains(name.getCommunityId()))
                .toList();
        Set<Long> playedWithTheViewer = gamesTogether.findPersonsWhoPlayedWith(
                besideTheViewer.stream().map(name -> name.getPerson().getId()).toList(), principal.id());
        return besideTheViewer.stream()
                .filter(name -> !playedWithTheViewer.contains(name.getPerson().getId()))
                .map(Membership::getId)
                .collect(Collectors.toSet());
    }

    private Map<Long, Set<Long>> teamsOf(Stream<Membership> typedNames) {
        Set<Long> personIds =
                typedNames.map(member -> member.getPerson().getId()).collect(Collectors.toSet());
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
