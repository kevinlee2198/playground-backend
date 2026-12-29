package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityNames;
import com.wilton.playground.league.shared.service.MembershipService;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class OrganizationServiceImpl implements OrganizationService {

    private static final Logger log = LoggerFactory.getLogger(OrganizationServiceImpl.class);

    static final String ORGANIZATION_RESOURCE_KIND = ResourceKinds.ORGANIZATION;

    private final OrganizationRepository organizationRepository;
    private final MembershipService membershipService;
    private final LeaguePermissionContext permissionContext;
    private final Communities communities;

    @Autowired
    OrganizationServiceImpl(
            OrganizationRepository organizationRepository,
            MembershipService membershipService,
            LeaguePermissionContext permissionContext,
            Communities communities) {
        this.organizationRepository = organizationRepository;
        this.membershipService = membershipService;
        this.permissionContext = permissionContext;
        this.communities = communities;
    }

    @Override
    @Transactional
    public Organization createOrganization(CreateOrganizationRequest request, PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(principal, resource(null, Map.of()), PlaygroundResourceAction.CREATE);

        Optional<Organization> replayed = findCreatedOrganization(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        CommunityNames.requireText(request.name());

        Organization organization = new Organization();
        organization.setName(request.name());
        organization.setDescription(request.description());
        organization.setCreatedByUserId(principal.id());
        organization.setRequestId(request.requestId());
        Organization saved = organizationRepository.saveAndFlush(organization);

        membershipService.join(
                CommunityKind.ORGANIZATION, saved.getId(), principal.id(), MembershipRole.ADMIN, principal.id());

        log.debug("Organization {} created by user {}", saved.getId(), principal.id());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Organization> findCreatedOrganization(
            CreateOrganizationRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.requestId(), "requestId");
        return communities.findCreated(Organization.class, request.requestId(), principal);
    }

    @Override
    @Transactional
    public Organization updateOrganization(UpdateOrganizationRequest request, PlaygroundPrincipal principal) {
        Organization organization = lockedOrganization(request.organizationId());
        permissionContext.assertAllowed(
                principal, resource(organization.getId(), ownerAttrs(organization)), PlaygroundResourceAction.UPDATE);
        if (organization.isArchived()) {
            throw new OrganizationArchivedException(organization.getId());
        }

        if (request.name() != null) {
            CommunityNames.requireText(request.name());
            organization.setName(request.name());
        }
        if (request.description() != null) {
            organization.setDescription(request.description());
        }

        return organizationRepository.save(organization);
    }

    @Override
    @Transactional
    public Organization archiveOrganization(Long organizationId, PlaygroundPrincipal principal) {
        Organization organization = lockedOrganization(organizationId);
        permissionContext.assertAllowed(
                principal, resource(organization.getId(), ownerAttrs(organization)), PlaygroundResourceAction.ARCHIVE);

        if (organization.isArchived()) {
            return organization;
        }
        organization.setArchivedAt(Instant.now());
        Organization saved = organizationRepository.saveAndFlush(organization);
        log.debug("Organization {} archived by user {}", saved.getId(), principal.id());
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Organization> findById(Long organizationId) {
        return organizationRepository.findById(organizationId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Organization> findAllByIds(Collection<Long> ids) {
        return organizationRepository.findAllById(ids);
    }

    @Override
    @Transactional(readOnly = true)
    public Organization requireById(Long organizationId) {
        return organizationRepository
                .findById(organizationId)
                .orElseThrow(() -> new OrganizationNotFoundException(organizationId));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Organization> searchOrganizations(String nameContains, Scrollable scrollable) {
        if (!StringUtils.hasText(nameContains)) {
            return organizationRepository.findByArchivedAtIsNull(
                    scrollable.position(), scrollable.limit(), scrollable.sort());
        }
        return organizationRepository.findByArchivedAtIsNullAndNameContainingIgnoreCase(
                nameContains, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Organization> findMyOrganizations(PlaygroundPrincipal principal, Scrollable scrollable) {
        Set<Long> organizationIds = permissionContext.roles(principal).organizationIds();
        List<Organization> orgs = organizationIds.isEmpty()
                ? List.of()
                : organizationRepository.findAllById(organizationIds).stream()
                        .filter(o -> !o.isArchived())
                        .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                        .toList();
        return Window.from(orgs, _ -> ScrollPosition.keyset(), false);
    }

    private Organization lockedOrganization(Long organizationId) {
        Organization organization = requireById(organizationId);
        communities.lock(organization);
        return organization;
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(ORGANIZATION_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> ownerAttrs(Organization organization) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(organization.getId().toString()));
        return attrs;
    }
}
