package com.wilton.playground.league.shared.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.casual.domain.Group;
import com.wilton.playground.league.casual.domain.GroupStatus;
import com.wilton.playground.league.casual.repository.GroupRepository;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.resource.domain.UploadPurpose;
import com.wilton.playground.resource.service.UploadTargetDecision;
import com.wilton.playground.resource.service.UploadTargetGuard;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Who may set, replace or remove a league, group or organization logo: load, then {@code read} and {@code update}
 * in one Cerbos call, then the archived check. Only a caller who holds {@code update} learns the target is archived.
 */
@Component
public class LogoUploadGuard implements UploadTargetGuard {
    private static final Logger log = LoggerFactory.getLogger(LogoUploadGuard.class);

    public static final String TARGET_ARCHIVED = "TARGET_ARCHIVED";

    private final LeagueRepository leagueRepository;
    private final GroupRepository groupRepository;
    private final OrganizationRepository organizationRepository;
    private final LeaguePermissionContext permissionContext;

    @Autowired
    public LogoUploadGuard(
            LeagueRepository leagueRepository,
            GroupRepository groupRepository,
            OrganizationRepository organizationRepository,
            LeaguePermissionContext permissionContext) {
        this.leagueRepository = leagueRepository;
        this.groupRepository = groupRepository;
        this.organizationRepository = organizationRepository;
        this.permissionContext = permissionContext;
    }

    @Override
    public Set<UploadPurpose> purposes() {
        return EnumSet.of(UploadPurpose.LEAGUE_LOGO, UploadPurpose.GROUP_LOGO, UploadPurpose.ORGANIZATION_LOGO);
    }

    @Override
    public UploadTargetDecision check(UploadPurpose purpose, Long targetId, PlaygroundPrincipal principal) {
        return switch (purpose) {
            case LEAGUE_LOGO -> checkLeague(targetId, principal);
            case GROUP_LOGO -> checkGroup(targetId, principal);
            case ORGANIZATION_LOGO -> checkOrganization(targetId, principal);
            default -> throw new IllegalArgumentException("Not a logo purpose: " + purpose);
        };
    }

    private UploadTargetDecision checkLeague(Long leagueId, PlaygroundPrincipal principal) {
        Optional<League> found = leagueRepository.findById(leagueId);
        if (found.isEmpty()) {
            return new UploadTargetDecision.NotFound();
        }
        League league = found.get();
        return decide(principal, permissionContext.leagueResource(league), league.getStatus() == LeagueStatus.ARCHIVED);
    }

    private UploadTargetDecision checkGroup(Long groupId, PlaygroundPrincipal principal) {
        Optional<Group> found = groupRepository.findById(groupId);
        if (found.isEmpty()) {
            return new UploadTargetDecision.NotFound();
        }
        Group group = found.get();
        return decide(
                principal,
                resource(ResourceKinds.GROUP, groupId, "groupId"),
                group.getStatus() == GroupStatus.ARCHIVED);
    }

    private UploadTargetDecision checkOrganization(Long organizationId, PlaygroundPrincipal principal) {
        Optional<Organization> found = organizationRepository.findById(organizationId);
        if (found.isEmpty()) {
            return new UploadTargetDecision.NotFound();
        }
        Organization organization = found.get();
        return decide(
                principal,
                resource(ResourceKinds.ORGANIZATION, organizationId, "organizationId"),
                organization.getArchivedAt() != null);
    }

    /** C2 order on one batched verdict: unreadable is not found, then no update is denied, then archived. */
    private UploadTargetDecision decide(PlaygroundPrincipal principal, PermissionResource resource, boolean archived) {
        Map<PlaygroundResourceAction, Boolean> verdicts = permissionContext
                .isAllowedMany(
                        principal,
                        List.of(new PermissionActionsOnResource(
                                resource, PlaygroundResourceAction.READ, PlaygroundResourceAction.UPDATE)))
                .getOrDefault(resource, Map.of());
        if (!Boolean.TRUE.equals(verdicts.get(PlaygroundResourceAction.READ))) {
            logDenied(principal, resource, PlaygroundResourceAction.READ, "NOT_FOUND");
            return new UploadTargetDecision.NotFound();
        }
        if (!Boolean.TRUE.equals(verdicts.get(PlaygroundResourceAction.UPDATE))) {
            logDenied(principal, resource, PlaygroundResourceAction.UPDATE, "DENIED");
            return new UploadTargetDecision.Denied();
        }
        if (archived) {
            return new UploadTargetDecision.Unavailable(TARGET_ARCHIVED);
        }
        return new UploadTargetDecision.Allowed();
    }

    /** The same attributes as {@code GroupServiceImpl.attrsFor} and {@code OrganizationServiceImpl.ownerAttrs}. */
    private static PermissionResource resource(String kind, Long id, String idAttribute) {
        return PermissionResource.builder()
                .kind(kind)
                .id(id.toString())
                .putAttribute(idAttribute, PermissionAttribute.stringValue(id.toString()))
                .build();
    }

    private static void logDenied(
            PlaygroundPrincipal principal,
            PermissionResource resource,
            PlaygroundResourceAction action,
            String outcome) {
        log.warn(
                "authz_denied principalId={} kind={} id={} action={} outcome={}",
                principal.id(),
                resource.getKind(),
                resource.getId(),
                action,
                outcome);
    }
}
