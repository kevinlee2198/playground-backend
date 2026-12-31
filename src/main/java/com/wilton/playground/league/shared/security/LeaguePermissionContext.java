package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueTeamPlayer;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.security.CommunityRoles;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.Community;
import com.wilton.playground.league.shared.domain.Invitation;
import com.wilton.playground.league.shared.domain.Membership;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
public class LeaguePermissionContext {

    private static final Logger log = LoggerFactory.getLogger(LeaguePermissionContext.class);

    private final PermissionService permissionService;
    private final LeaguePrincipalAttributes leagueAttrs;

    @Autowired
    public LeaguePermissionContext(PermissionService permissionService, LeaguePrincipalAttributes leagueAttrs) {
        this.permissionService = permissionService;
        this.leagueAttrs = leagueAttrs;
    }

    public PermissionPrincipal buildPrincipal(PlaygroundPrincipal principal) {
        if (principal == null) {
            return SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);
        }
        Map<String, PermissionAttribute> attributes = new HashMap<>();
        attributes.put("communityRoles", roleMapAttr(roles(principal).byCommunityId()));
        attributes.put("captainOfLeagueTeamIds", idListAttr(leagueAttrs.captainOfLeagueTeamIds(principal)));

        return PermissionPrincipal.builder()
                .id(Objects.toString(principal.id(), ""))
                .roles(Set.of("user"))
                .attributes(attributes)
                .build();
    }

    public CommunityRoles roles(PlaygroundPrincipal principal) {
        return principal == null ? CommunityRoles.NONE : leagueAttrs.communityRoles(principal);
    }

    public void assertAllowed(
            PlaygroundPrincipal principal, PermissionResource resource, PlaygroundResourceAction action) {
        if (!isAllowed(principal, resource, action)) {
            SecurityUtil.logDenied(log, principal, resource.getKind(), resource.getId(), action, "DENIED");
            throw new AccessDeniedException("User " + SecurityUtil.signedInId(principal) + " is not permitted to "
                    + action + " on " + resource.getKind());
        }
    }

    public void requireReadable(
            PlaygroundPrincipal principal, PermissionResource resource, Supplier<? extends RuntimeException> notFound) {
        if (!isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
            SecurityUtil.logDenied(
                    log, principal, resource.getKind(), resource.getId(), PlaygroundResourceAction.READ, "NOT_FOUND");
            throw notFound.get();
        }
    }

    public void assertOwnerAdmin(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            OwnerType ownerType,
            Long ownerId,
            PlaygroundResourceAction action) {
        try {
            assertAllowed(principal, resource, action);
        } catch (AccessDeniedException e) {
            if (ownerType == OwnerType.LEAGUE) {
                throw new InsufficientLeagueRoleException(ownerId, "LEAGUE_ADMIN");
            }
            throw new InsufficientGroupRoleException(ownerId, "GROUP_ADMIN");
        }
    }

    public void assertLeagueAdmin(PlaygroundPrincipal principal, League league, PlaygroundResourceAction action) {
        assertOwnerAdmin(principal, leagueResource(league), OwnerType.LEAGUE, league.getId(), action);
    }

    public boolean isAllowed(
            PlaygroundPrincipal principal, PermissionResource resource, PlaygroundResourceAction action) {
        PermissionPrincipal permPrincipal = buildPrincipal(principal);
        Map<PlaygroundResourceAction, Boolean> result =
                permissionService.hasPermission(permPrincipal, new PermissionActionsOnResource(resource, action));
        return Boolean.TRUE.equals(result.get(action));
    }

    public Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> isAllowedMany(
            PlaygroundPrincipal principal, List<PermissionActionsOnResource> actionsOnResources) {
        if (actionsOnResources.isEmpty()) {
            return Map.of();
        }
        return permissionService.hasPermission(buildPrincipal(principal), actionsOnResources);
    }

    /** The answer to every question. A question without a request is about something not possible now: false. */
    public <Q> Map<Q, Boolean> answer(
            Set<Q> questions, Map<Q, PermissionActionsOnResource> requests, PlaygroundPrincipal principal) {
        Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> answers =
                isAllowedMany(principal, List.copyOf(requests.values()));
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

    public boolean isListAllowed(PlaygroundPrincipal principal, String resourceKind, Long communityId) {
        return principal != null
                && isAllowed(principal, resourceIn(communityId, resourceKind, null), PlaygroundResourceAction.LIST);
    }

    public static PermissionResource resourceIn(Long communityId, String resourceKind, Long resourceId) {
        return PermissionResource.builder()
                .kind(resourceKind)
                .id(resourceId == null ? null : resourceId.toString())
                .attributes(communityAttributes(communityId))
                .build();
    }

    public PermissionResource communityResource(Community community) {
        return switch (community.getKind()) {
            case LEAGUE -> leagueResource((League) community);
            case GROUP -> groupResource(community.getId());
            case ORGANIZATION -> organizationResource(community.getId());
        };
    }

    public static PermissionResource groupResource(Long groupId) {
        return resourceIn(groupId, ResourceKinds.GROUP, groupId);
    }

    public static PermissionResource organizationResource(Long organizationId) {
        return resourceIn(organizationId, ResourceKinds.ORGANIZATION, organizationId);
    }

    public static PermissionResource membershipResource(Membership membership) {
        return membershipResource(membership.getCommunityId(), membership.getId(), membership.getUserId());
    }

    public static PermissionResource membershipResource(Long communityId, Long membershipId, Long userId) {
        Map<String, PermissionAttribute> attributes = communityAttributes(communityId);
        if (userId != null) {
            attributes.put("userId", PermissionAttribute.stringValue(userId.toString()));
        }
        return PermissionResource.builder()
                .kind(ResourceKinds.MEMBERSHIP)
                .id(membershipId == null ? null : membershipId.toString())
                .attributes(attributes)
                .build();
    }

    /** A member together with the teams they are on, so that a captain of one of them is known. */
    public static PermissionResource membershipResource(Membership membership, Set<Long> leagueTeamIds) {
        PermissionResource member = membershipResource(membership);
        Map<String, PermissionAttribute> attributes = new HashMap<>(member.getAttributes());
        attributes.put("teamIds", idListAttr(leagueTeamIds));
        return PermissionResource.builder()
                .kind(member.getKind())
                .id(member.getId())
                .attributes(attributes)
                .build();
    }

    public static PermissionResource teamResource(Long teamId, League league) {
        Map<String, PermissionAttribute> attributes = leagueAttributes(league);
        attributes.put("teamIds", idListAttr(teamId == null ? Set.of() : Set.of(teamId)));
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE_TEAM)
                .id(teamId == null ? null : teamId.toString())
                .attributes(attributes)
                .build();
    }

    public static PermissionResource teamPlayerResource(LeagueTeamPlayer player, Long leagueId) {
        Map<String, PermissionAttribute> attributes = communityAttributes(leagueId);
        attributes.put("teamIds", idListAttr(Set.of(player.getTeamId())));
        if (player.getUserId() != null) {
            attributes.put(
                    "userId", PermissionAttribute.stringValue(player.getUserId().toString()));
        }
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE_TEAM_PLAYER)
                .id(player.getId().toString())
                .attributes(attributes)
                .build();
    }

    public static PermissionResource invitationResource(Invitation invitation) {
        Map<String, PermissionAttribute> attributes = communityAttributes(invitation.getCommunityId());
        attributes.put(
                "inviteeUserId",
                PermissionAttribute.stringValue(invitation.getInviteeUserId().toString()));
        return PermissionResource.builder()
                .kind(ResourceKinds.INVITATION)
                .id(invitation.getId().toString())
                .attributes(attributes)
                .build();
    }

    public static Map<String, PermissionAttribute> communityAttributes(Long communityId) {
        Map<String, PermissionAttribute> attributes = new HashMap<>();
        attributes.put("communityId", PermissionAttribute.stringValue(communityId.toString()));
        return attributes;
    }

    public static Map<String, PermissionAttribute> leagueAttributes(League league) {
        return leagueAttributes(league.getId(), league.getVisibility());
    }

    private static Map<String, PermissionAttribute> leagueAttributes(Long leagueId, LeagueVisibility visibility) {
        Map<String, PermissionAttribute> attrs = communityAttributes(leagueId);
        attrs.put("leagueVisibility", PermissionAttribute.stringValue(visibility.name()));
        return attrs;
    }

    public PermissionResource leagueResource(League league) {
        return leagueResource(league.getId(), league.getVisibility());
    }

    public PermissionResource leagueResource(Long leagueId, LeagueVisibility visibility) {
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE)
                .id(leagueId.toString())
                .attributes(leagueAttributes(leagueId, visibility))
                .build();
    }

    public static PermissionResource seasonResource(Long seasonId, League league) {
        return PermissionResource.builder()
                .kind(ResourceKinds.SEASON)
                .id(seasonId == null ? null : seasonId.toString())
                .attributes(leagueAttributes(league))
                .build();
    }

    public PermissionResource gameResultResource(Long gameId, League league, List<Long> leagueTeamIds) {
        return gameResultResource(gameId, league.getId(), league.getVisibility(), leagueTeamIds);
    }

    public PermissionResource gameResultResource(
            Long gameId, League league, List<Long> leagueTeamIds, GameResult resultOrNull) {
        PermissionResource game = gameResultResource(gameId, league, leagueTeamIds);
        Map<String, PermissionAttribute> attrs = new HashMap<>(game.getAttributes());
        attrs.put(
                "reportedByTeamIds", idListAttr(resultOrNull == null ? Set.of() : resultOrNull.getReportedByTeamIds()));
        if (resultOrNull != null) {
            attrs.put(
                    "reportedById",
                    PermissionAttribute.stringValue(
                            resultOrNull.getReportedById().toString()));
        }
        return PermissionResource.builder()
                .kind(game.getKind())
                .id(game.getId())
                .attributes(attrs)
                .build();
    }

    public PermissionResource gameResultResource(
            Long gameId, Long leagueId, LeagueVisibility visibility, List<Long> leagueTeamIds) {
        Map<String, PermissionAttribute> attrs = leagueAttributes(leagueId, visibility);
        List<PermissionAttribute> teamIdAttrs = leagueTeamIds.stream()
                .filter(Objects::nonNull)
                .map(id -> PermissionAttribute.stringValue(id.toString()))
                .toList();
        attrs.put("teamIds", PermissionAttribute.listValue(teamIdAttrs));
        return PermissionResource.builder()
                .kind(ResourceKinds.GAME_RESULT)
                .id(gameId.toString())
                .attributes(attrs)
                .build();
    }

    private static PermissionAttribute idListAttr(Set<Long> ids) {
        return PermissionAttribute.listValue(ids.stream()
                .map(id -> PermissionAttribute.stringValue(id.toString()))
                .toList());
    }

    private static PermissionAttribute roleMapAttr(Map<Long, MembershipRole> roles) {
        Map<String, PermissionAttribute> converted = new HashMap<>();
        roles.forEach((communityId, role) ->
                converted.put(communityId.toString(), PermissionAttribute.stringValue(role.name())));
        return PermissionAttribute.mapValue(converted);
    }
}
