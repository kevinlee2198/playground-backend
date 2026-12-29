package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.CommunityActions;
import com.wilton.playground.league.shared.service.CommunityQuestion;
import com.wilton.playground.league.shared.service.CommunityQuestion.Kind;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityRule;
import com.wilton.playground.league.shared.service.impl.CommunityRules.CommunityState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class CommunityActionsImpl implements CommunityActions {

    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final OrganizationRepository organizationRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    CommunityActionsImpl(
            LeagueRepository leagueRepository,
            GroupRepository groupRepository,
            OrganizationRepository organizationRepository,
            LeaguePermissionContext permissionContext) {
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
        this.organizationRepository = organizationRepository;
        this.permissionContext = permissionContext;
    }

    private record Community(Long id, CommunityState state, PermissionResource resource) {}

    @Override
    @Transactional(readOnly = true)
    public Map<CommunityQuestion, Boolean> can(Set<CommunityQuestion> questions, PlaygroundPrincipal principal) {
        if (principal == null) {
            return questions.stream().collect(Collectors.toMap(Function.identity(), _ -> false));
        }
        Map<CommunityQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        questions.stream()
                .collect(Collectors.groupingBy(CommunityQuestion::kind))
                .forEach((kind, about) -> requests.putAll(requestsForWhatIsPossibleNow(kind, about)));
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers =
                permissionContext.isAllowedMany(principal, List.copyOf(requests.values()));
        return questions.stream()
                .collect(Collectors.toMap(
                        Function.identity(), question -> isPermitted(requests.get(question), answers)));
    }

    private Map<CommunityQuestion, PermissionActionsOnResource> requestsForWhatIsPossibleNow(
            Kind kind, List<CommunityQuestion> questions) {
        Set<Long> ids = questions.stream().map(CommunityQuestion::id).collect(Collectors.toSet());
        Map<Long, Community> communities =
                communities(kind, ids).collect(Collectors.toMap(Community::id, Function.identity()));
        Map<CommunityQuestion, PermissionActionsOnResource> requests = new HashMap<>();
        for (CommunityQuestion question : questions) {
            CommunityRule rule = CommunityRules.RULES.get(question.action());
            Community community = communities.get(question.id());
            if (community != null && rule.possibleNow().test(community.state())) {
                requests.put(question, new PermissionActionsOnResource(community.resource(), rule.policyActions()));
            }
        }
        return requests;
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

    private Stream<Community> communities(Kind kind, Set<Long> ids) {
        return switch (kind) {
            case LEAGUE ->
                leagueRepository.findAllById(ids).stream()
                        .map(league -> new Community(
                                league.getId(),
                                new CommunityState(league.getStatus() == LeagueStatus.ARCHIVED),
                                permissionContext.leagueResource(league)));
            case GROUP ->
                groupRepository.findAllById(ids).stream()
                        .map(group -> new Community(
                                group.getId(),
                                new CommunityState(group.getStatus() == GroupStatus.ARCHIVED),
                                resource(ResourceKinds.GROUP, group.getId(), "groupId")));
            case ORGANIZATION ->
                organizationRepository.findAllById(ids).stream()
                        .map(organization -> new Community(
                                organization.getId(),
                                new CommunityState(organization.getArchivedAt() != null),
                                resource(ResourceKinds.ORGANIZATION, organization.getId(), "organizationId")));
        };
    }

    private static PermissionResource resource(String kind, Long id, String idAttribute) {
        return PermissionResource.builder()
                .kind(kind)
                .id(id.toString())
                .putAttribute(idAttribute, PermissionAttribute.stringValue(id.toString()))
                .build();
    }
}
