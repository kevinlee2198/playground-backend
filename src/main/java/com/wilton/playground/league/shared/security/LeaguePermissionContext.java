package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupRole;
import com.wilton.playground.league.competition.domain.GameResult;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.exception.InsufficientGroupRoleException;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.OwnerType;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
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
    private final LeagueRepository leagueRepository;

    @Autowired
    public LeaguePermissionContext(
            PermissionService permissionService,
            LeaguePrincipalAttributes leagueAttrs,
            LeagueRepository leagueRepository) {
        this.permissionService = permissionService;
        this.leagueAttrs = leagueAttrs;
        this.leagueRepository = leagueRepository;
    }

    public PermissionPrincipal buildPrincipal(PlaygroundPrincipal principal) {
        if (principal == null) {
            return SecurityUtil.convertPlaygroundUserToPermissionPrincipal(principal);
        }
        Set<Long> orgAdminIds = orgAdminIds(principal);
        Map<Long, LeagueRole> leagueRoles = leagueRoles(principal);
        Map<Long, GroupRole> groupRoles = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_GROUP_ROLES, () -> leagueAttrs.loadGroupRoles(principal.id()));
        Set<Long> captainOfLeagueTeamIds = principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_CAPTAIN_OF_LEAGUE_TEAM_IDS,
                () -> leagueAttrs.loadCaptainOfLeagueTeamIds(principal.id()));

        Map<String, PermissionAttribute> attributes = new HashMap<>();
        attributes.put("orgAdminIds", idListAttr(orgAdminIds));
        attributes.put("leagueRoles", roleMapAttr(leagueRoles, LeagueRole::name));
        attributes.put("groupRoles", roleMapAttr(groupRoles, GroupRole::name));
        attributes.put("captainOfLeagueTeamIds", idListAttr(captainOfLeagueTeamIds));

        return PermissionPrincipal.builder()
                .id(Objects.toString(principal.id(), ""))
                .roles(Set.of("user"))
                .attributes(attributes)
                .build();
    }

    public Set<Long> orgAdminIds(PlaygroundPrincipal principal) {
        if (principal == null) {
            return Set.of();
        }
        return principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS, () -> leagueAttrs.loadOrgAdminIds(principal.id()));
    }

    public Map<Long, LeagueRole> leagueRoles(PlaygroundPrincipal principal) {
        if (principal == null) {
            return Map.of();
        }
        return principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> leagueAttrs.loadLeagueRoles(principal.id()));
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

    public Map<String, PermissionAttribute> ownerAttributes(OwnerType ownerType, Long ownerId) {
        Long organizationId = ownerType == OwnerType.LEAGUE
                ? leagueRepository
                        .findById(ownerId)
                        .map(League::getOrganizationId)
                        .orElse(null)
                : null;
        return ownerAttributes(ownerType, ownerId, organizationId);
    }

    public Map<String, PermissionAttribute> ownerAttributes(OwnerType ownerType, Long ownerId, Long organizationId) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("ownerType", PermissionAttribute.stringValue(ownerType.name()));
        attrs.put("ownerId", PermissionAttribute.stringValue(ownerId.toString()));
        if (ownerType == OwnerType.LEAGUE) {
            attrs.putAll(leagueAttributes(ownerId, organizationId));
        } else {
            attrs.put("groupId", PermissionAttribute.stringValue(ownerId.toString()));
        }
        return attrs;
    }

    public boolean isOwnerListAllowed(
            PlaygroundPrincipal principal,
            String resourceKind,
            OwnerType ownerType,
            Long ownerId,
            Long organizationId) {
        if (principal == null) {
            return false;
        }
        PermissionResource resource = PermissionResource.builder()
                .kind(resourceKind)
                .id(ownerId.toString())
                .attributes(ownerAttributes(ownerType, ownerId, organizationId))
                .build();
        Map<PlaygroundResourceAction, Boolean> verdict = isAllowedMany(
                        principal, List.of(new PermissionActionsOnResource(resource, PlaygroundResourceAction.LIST)))
                .getOrDefault(resource, Map.of());
        return Boolean.TRUE.equals(verdict.get(PlaygroundResourceAction.LIST));
    }

    /** What the policies ask about a league. One without an organization is told without {@code organizationId}. */
    public static Map<String, PermissionAttribute> leagueAttributes(Long leagueId, Long organizationId) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(leagueId.toString()));
        if (organizationId != null) {
            attrs.put("organizationId", PermissionAttribute.stringValue(organizationId.toString()));
        }
        return attrs;
    }

    public static Map<String, PermissionAttribute> leagueAttributes(League league) {
        return leagueAttributes(league.getId(), league.getOrganizationId(), league.getVisibility());
    }

    private static Map<String, PermissionAttribute> leagueAttributes(
            Long leagueId, Long organizationId, LeagueVisibility visibility) {
        Map<String, PermissionAttribute> attrs = leagueAttributes(leagueId, organizationId);
        attrs.put("leagueVisibility", PermissionAttribute.stringValue(visibility.name()));
        return attrs;
    }

    public PermissionResource leagueResource(League league) {
        return leagueResource(league.getId(), league.getOrganizationId(), league.getVisibility());
    }

    public PermissionResource leagueResource(Long leagueId, Long organizationId, LeagueVisibility visibility) {
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE)
                .id(leagueId.toString())
                .attributes(leagueAttributes(leagueId, organizationId, visibility))
                .build();
    }

    public PermissionResource leagueMembershipOwnerResource(Long leagueId, Long organizationId) {
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE_MEMBERSHIP)
                .id(leagueId.toString())
                .attributes(leagueAttributes(leagueId, organizationId))
                .build();
    }

    public PermissionResource gameResultResource(Long gameId, League league, List<Long> leagueTeamIds) {
        return gameResultResource(
                gameId, league.getId(), league.getOrganizationId(), league.getVisibility(), leagueTeamIds);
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
            Long gameId, Long leagueId, Long organizationId, LeagueVisibility visibility, List<Long> leagueTeamIds) {
        Map<String, PermissionAttribute> attrs = leagueAttributes(leagueId, organizationId, visibility);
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

    private static <E extends Enum<E>> PermissionAttribute roleMapAttr(Map<Long, E> roles, Function<E, String> nameFn) {
        Map<String, PermissionAttribute> converted = new HashMap<>();
        for (Map.Entry<Long, E> entry : roles.entrySet()) {
            converted.put(entry.getKey().toString(), PermissionAttribute.stringValue(nameFn.apply(entry.getValue())));
        }
        return PermissionAttribute.mapValue(converted);
    }
}
