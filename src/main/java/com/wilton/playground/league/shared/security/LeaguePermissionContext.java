package com.wilton.playground.league.shared.security;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.service.PermissionService;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.GroupRole;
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

/**
 * Helper that builds a {@link PermissionPrincipal} populated with the four league principal
 * attributes that {@code derived_roles_league.yaml} consumes (orgAdminIds, leagueRoles,
 * groupRoles, captainOfLeagueTeamIds), and invokes the Cerbos check via {@link PermissionService}.
 *
 * <p>Attribute loading is lazy per {@link PlaygroundPrincipal#getAttribute(String, Supplier)},
 * so each loader runs at most once per request regardless of how many authorization checks the
 * service performs.
 */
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

    /**
     * Builds a {@link PermissionPrincipal} with the four league-role attribute maps attached.
     * Attribute values are memoised on the principal via {@link PlaygroundPrincipal#getAttribute}.
     */
    public PermissionPrincipal buildPrincipal(PlaygroundPrincipal principal) {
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

    /** Orgs the principal administers — the memoised value Cerbos receives as {@code orgAdminIds}. */
    public Set<Long> orgAdminIds(PlaygroundPrincipal principal) {
        return principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_ORG_ADMIN_IDS, () -> leagueAttrs.loadOrgAdminIds(principal.id()));
    }

    /** The principal's active league roles — the memoised value Cerbos receives as {@code leagueRoles}. */
    public Map<Long, LeagueRole> leagueRoles(PlaygroundPrincipal principal) {
        return principal.getAttribute(
                LeaguePrincipalAttributes.ATTR_LEAGUE_ROLES, () -> leagueAttrs.loadLeagueRoles(principal.id()));
    }

    /**
     * Runs a Cerbos permission check for the given action on the given resource. Throws
     * {@link AccessDeniedException} when Cerbos denies.
     */
    public void assertAllowed(
            PlaygroundPrincipal principal, PermissionResource resource, PlaygroundResourceAction action) {
        if (!isAllowed(principal, resource, action)) {
            log.warn(
                    "authz_denied principalId={} kind={} id={} action={} outcome=DENIED",
                    principal.id(),
                    resource.getKind(),
                    resource.getId(),
                    action);
            throw new AccessDeniedException(
                    "User " + principal.id() + " is not permitted to " + action + " on " + resource.getKind());
        }
    }

    /**
     * Authorize-before-reveal step: checks {@code READ} on the resource and, when denied, throws the
     * caller's "not found" exception so an unreadable resource is indistinguishable from a missing
     * one. Call it before any action check that would otherwise reveal the resource exists.
     */
    public void requireReadable(
            PlaygroundPrincipal principal, PermissionResource resource, Supplier<? extends RuntimeException> notFound) {
        if (!isAllowed(principal, resource, PlaygroundResourceAction.READ)) {
            log.warn(
                    "authz_denied principalId={} kind={} id={} action=READ outcome=NOT_FOUND",
                    principal.id(),
                    resource.getKind(),
                    resource.getId());
            throw notFound.get();
        }
    }

    /**
     * Owner-admin action check for invitations and invite links; a denial (logged by {@link
     * #assertAllowed}) becomes the owner's role error.
     */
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

    /**
     * Non-throwing variant, for callers where the answer needs to be a boolean rather than an
     * exception.
     */
    public boolean isAllowed(
            PlaygroundPrincipal principal, PermissionResource resource, PlaygroundResourceAction action) {
        PermissionPrincipal permPrincipal = buildPrincipal(principal);
        Map<PlaygroundResourceAction, Boolean> result =
                permissionService.hasPermission(permPrincipal, new PermissionActionsOnResource(resource, action));
        return Boolean.TRUE.equals(result.get(action));
    }

    /**
     * Batched non-throwing check: one Cerbos call for every resource in {@code actionsOnResources},
     * built with a single principal. An empty list returns an empty map without calling Cerbos.
     * Callers pass each resource instance once — the result is keyed by resource identity.
     */
    public Map<PermissionResource, Map<PlaygroundResourceAction, Boolean>> isAllowedMany(
            PlaygroundPrincipal principal, List<PermissionActionsOnResource> actionsOnResources) {
        if (actionsOnResources.isEmpty()) {
            return Map.of();
        }
        return permissionService.hasPermission(buildPrincipal(principal), actionsOnResources);
    }

    /**
     * Populates {@code ownerType}, {@code ownerId}, and — for {@code OwnerType.LEAGUE} — {@code
     * leagueId} and {@code organizationId} (looked up via the {@link LeagueRepository}). For {@code
     * OwnerType.GROUP} sets {@code groupId}. Callers overlay additional per-action attributes
     * (status, tokenMatches, tokenValid, ...) on top of this base.
     *
     * <p>When the league cannot be resolved, {@code organizationId} is omitted; the Cerbos policy's
     * {@code has(...)} guard handles the missing-attribute case.
     *
     * <p>Today this is called once per top-level mutation, so the extra {@code findById} round-trip
     * is cheap. If future PRs introduce endpoints that authorize a batch of owner-keyed resources
     * (e.g. a list of invitations across multiple leagues), memoise the lookup on the principal
     * via {@code PlaygroundPrincipal#getAttribute(String, Supplier)} to avoid N+1 queries.
     */
    public Map<String, PermissionAttribute> ownerAttributes(OwnerType ownerType, Long ownerId) {
        Long organizationId = ownerType == OwnerType.LEAGUE
                ? leagueRepository
                        .findById(ownerId)
                        .map(League::getOrganizationId)
                        .orElse(null)
                : null;
        return ownerAttributes(ownerType, ownerId, organizationId);
    }

    /**
     * {@link #ownerAttributes(OwnerType, Long)} for a caller that already holds the league's {@code
     * organizationId} (null for a GROUP owner), so no lookup runs.
     */
    public Map<String, PermissionAttribute> ownerAttributes(OwnerType ownerType, Long ownerId, Long organizationId) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("ownerType", PermissionAttribute.stringValue(ownerType.name()));
        attrs.put("ownerId", PermissionAttribute.stringValue(ownerId.toString()));
        if (ownerType == OwnerType.LEAGUE) {
            attrs.put("leagueId", PermissionAttribute.stringValue(ownerId.toString()));
            if (organizationId != null) {
                attrs.put("organizationId", PermissionAttribute.stringValue(organizationId.toString()));
            }
        } else {
            attrs.put("groupId", PermissionAttribute.stringValue(ownerId.toString()));
        }
        return attrs;
    }

    /**
     * The owner-level {@code list} check behind {@code League/Group.invitations} and {@code inviteLinks}: one
     * {@code resourceKind} resource whose id is the owner id (no single row; as {@link
     * #leagueMembershipOwnerResource}) carrying only the owner attributes, checked in a single {@link
     * #isAllowedMany} call. A null or anonymous principal is denied without calling Cerbos. Not logged — a denied
     * listing is an advisory read that returns an empty connection.
     */
    public boolean isOwnerListAllowed(
            PlaygroundPrincipal principal,
            String resourceKind,
            OwnerType ownerType,
            Long ownerId,
            Long organizationId) {
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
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

    /**
     * The {@code league} permission resource. {@code league.yaml}'s read rule needs {@code
     * leagueVisibility}; the derived roles need {@code leagueId} / {@code organizationId}.
     */
    public PermissionResource leagueResource(League league) {
        return leagueResource(league.getId(), league.getOrganizationId(), league.getVisibility());
    }

    public PermissionResource leagueResource(Long leagueId, Long organizationId, LeagueVisibility visibility) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(leagueId.toString()));
        attrs.put("organizationId", PermissionAttribute.stringValue(organizationId.toString()));
        attrs.put("leagueVisibility", PermissionAttribute.stringValue(visibility.name()));
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE)
                .id(leagueId.toString())
                .attributes(attrs)
                .build();
    }

    /**
     * The owner-level {@code league_membership} resource for {@code list} / {@code list_departed} on a league's
     * roster: no single row, so the id is the league id. Carries {@code leagueId} + {@code organizationId} for
     * the {@code league_member} / {@code league_admin} derived roles.
     */
    public PermissionResource leagueMembershipOwnerResource(Long leagueId, Long organizationId) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(leagueId.toString()));
        attrs.put("organizationId", PermissionAttribute.stringValue(organizationId.toString()));
        return PermissionResource.builder()
                .kind(ResourceKinds.LEAGUE_MEMBERSHIP)
                .id(leagueId.toString())
                .attributes(attrs)
                .build();
    }

    /**
     * Builds the {@code game_result} permission resource shared by the write path ({@code
     * GameResultServiceImpl}), including its {@code Game.viewerCan} league flags, so the attribute set
     * lives in exactly one place. {@code sourceTeamIds} are the {@code
     * LeagueTeam.id} values behind the game's team instances — the {@code team_captain_for_game}
     * derived role matches them against {@code principal.captainOfLeagueTeamIds}.
     */
    public PermissionResource gameResultResource(Long gameId, League league, List<Long> sourceTeamIds) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put(
                "leagueVisibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));
        List<PermissionAttribute> teamIdAttrs = sourceTeamIds.stream()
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
