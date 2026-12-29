package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.OrganizationAdmin;
import com.wilton.playground.league.competition.repository.OrganizationAdminRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.service.OrganizationService;
import com.wilton.playground.league.competition.service.dto.AddOrganizationAdminRequest;
import com.wilton.playground.league.competition.service.dto.CreateOrganizationRequest;
import com.wilton.playground.league.competition.service.dto.UpdateOrganizationRequest;
import com.wilton.playground.league.exception.LastAdminException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.shared.domain.DepartureReason;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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
    static final String ORGANIZATION_ADMIN_RESOURCE_KIND = ResourceKinds.ORGANIZATION_ADMIN;

    private final OrganizationRepository organizationRepository;
    private final OrganizationAdminRepository organizationAdminRepository;
    private final SlugGenerationService slugGenerationService;
    private final LeaguePermissionContext permissionContext;
    private final GameEventPublisher gameEventPublisher;
    private final EntityManager entityManager;

    @Autowired
    OrganizationServiceImpl(
            OrganizationRepository organizationRepository,
            OrganizationAdminRepository organizationAdminRepository,
            SlugGenerationService slugGenerationService,
            LeaguePermissionContext permissionContext,
            GameEventPublisher gameEventPublisher,
            EntityManager entityManager) {
        this.organizationRepository = organizationRepository;
        this.organizationAdminRepository = organizationAdminRepository;
        this.slugGenerationService = slugGenerationService;
        this.permissionContext = permissionContext;
        this.gameEventPublisher = gameEventPublisher;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public Organization createOrganization(CreateOrganizationRequest request, PlaygroundPrincipal principal) {
        permissionContext.assertAllowed(principal, resource(null, Map.of()), PlaygroundResourceAction.CREATE);

        Optional<Organization> replayed = findCreatedOrganization(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        String slug = slugGenerationService.generateSlug(
                request.name(), OwnerType.LEAGUE, candidate -> !organizationRepository.existsBySlug(candidate));

        Organization organization = new Organization();
        organization.setSlug(slug);
        organization.setName(request.name());
        organization.setDescription(request.description());
        organization.setCreatedByUserId(principal.id());
        organization.setRequestId(request.requestId());
        Organization saved = organizationRepository.saveAndFlush(organization);

        OrganizationAdmin admin = new OrganizationAdmin();
        admin.setOrganizationId(saved.getId());
        admin.setUserId(principal.id());
        admin.setInvitedById(principal.id());
        admin.setAcceptedAt(Instant.now());
        organizationAdminRepository.save(admin);

        log.debug("Organization {} created by user {}", saved.getId(), principal.id());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Organization> findCreatedOrganization(
            CreateOrganizationRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.requestId(), "requestId");
        return organizationRepository.findByCreatedByUserIdAndRequestId(principal.id(), request.requestId());
    }

    @Override
    @Transactional
    public Organization updateOrganization(UpdateOrganizationRequest request, PlaygroundPrincipal principal) {
        Organization organization = lockedOrganization(request.organizationId());
        permissionContext.assertAllowed(
                principal, resource(organization.getId(), ownerAttrs(organization)), PlaygroundResourceAction.UPDATE);
        if (organization.getArchivedAt() != null) {
            throw new OrganizationArchivedException(organization.getId());
        }

        if (request.name() != null) {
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

        if (organization.getArchivedAt() != null) {
            return organization;
        }
        organization.setArchivedAt(Instant.now());
        Organization saved = organizationRepository.saveAndFlush(organization);
        log.debug("Organization {} archived by user {}", saved.getId(), principal.id());
        return saved;
    }

    @Override
    @Transactional
    public Object addOrganizationAdmin(AddOrganizationAdminRequest request, PlaygroundPrincipal principal) {
        Organization organization = requireById(request.organizationId());
        permissionContext.assertAllowed(
                principal,
                adminResource(organization.getId(), null, ownerAttrs(organization)),
                PlaygroundResourceAction.ADD);

        if (organizationRepository.lockArchivedForShare(organization.getId()).orElse(false)) {
            throw new OrganizationArchivedException(organization.getId());
        }

        if (!request.isDirectAdd()) {
            throw new UnsupportedOperationException(
                    "Email-based admin adds must go through InvitationService.sendInvitations");
        }

        Long userId = request.userId();
        Optional<OrganizationAdmin> existing =
                organizationAdminRepository.findByOrganizationIdAndUserIdAndDepartedAtIsNull(
                        organization.getId(), userId);
        if (existing.isPresent()) {
            return existing.get();
        }

        OrganizationAdmin admin = new OrganizationAdmin();
        admin.setOrganizationId(organization.getId());
        admin.setUserId(userId);
        admin.setInvitedById(principal.id());
        admin.setAcceptedAt(Instant.now());
        return organizationAdminRepository.save(admin);
    }

    @Override
    @Transactional
    public OrganizationAdmin removeOrganizationAdmin(Long organizationId, Long userId, PlaygroundPrincipal principal) {
        Organization organization = requireById(organizationId);
        OrganizationAdmin admin = requireActiveAdmin(organization.getId(), userId);
        permissionContext.assertAllowed(
                principal,
                adminResource(organization.getId(), userId, ownerAttrs(organization)),
                PlaygroundResourceAction.REMOVE);

        requireNotSoleAdmin(organization.getId());
        admin.setDepartedAt(Instant.now());
        admin.setDepartureReason(DepartureReason.REMOVED);
        OrganizationAdmin saved = organizationAdminRepository.save(admin);
        gameEventPublisher.pushRoleLost(userId);
        if (userId.equals(principal.id())) {
            principal.attributes().clear();
        }
        return saved;
    }

    @Override
    @Transactional
    public OrganizationAdmin leaveOrganization(Long organizationId, PlaygroundPrincipal principal) {
        Organization organization = requireById(organizationId);
        OrganizationAdmin admin = requireActiveAdmin(organization.getId(), principal.id());
        permissionContext.assertAllowed(
                principal,
                adminResource(organization.getId(), principal.id(), ownerAttrs(organization)),
                PlaygroundResourceAction.LEAVE);

        requireNotSoleAdmin(organization.getId());
        admin.setDepartedAt(Instant.now());
        admin.setDepartureReason(DepartureReason.LEFT);
        OrganizationAdmin saved = organizationAdminRepository.save(admin);
        gameEventPublisher.pushRoleLost(principal.id());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Organization> resolveByIdOrSlug(String idOrSlug) {
        if (!StringUtils.hasText(idOrSlug)) {
            return Optional.empty();
        }
        Optional<Organization> byId = parseLong(idOrSlug).flatMap(organizationRepository::findById);
        if (byId.isPresent()) {
            return byId;
        }
        return organizationRepository.findBySlug(idOrSlug);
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
        List<OrganizationAdmin> admins = organizationAdminRepository.findByUserIdAndDepartedAtIsNull(principal.id());
        if (admins.isEmpty()) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        List<Long> orgIds =
                admins.stream().map(OrganizationAdmin::getOrganizationId).toList();
        List<Organization> orgs = organizationRepository.findAllById(orgIds).stream()
                .filter(o -> o.getArchivedAt() == null)
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .toList();
        return Window.from(orgs, _ -> ScrollPosition.keyset(), false);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<OrganizationAdmin> findActiveAdmins(Long organizationId, Scrollable scrollable) {
        return organizationAdminRepository.findByOrganizationIdAndDepartedAtIsNull(
                organizationId, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    private Organization lockedOrganization(Long organizationId) {
        Organization organization = requireById(organizationId);
        entityManager.refresh(organization, LockModeType.PESSIMISTIC_WRITE);
        return organization;
    }

    private OrganizationAdmin requireActiveAdmin(Long organizationId, Long userId) {
        return organizationAdminRepository
                .findByOrganizationIdAndUserIdAndDepartedAtIsNull(organizationId, userId)
                .orElseThrow(() -> new OrganizationNotFoundException(organizationId));
    }

    private void requireNotSoleAdmin(Long organizationId) {
        if (organizationAdminRepository.countByOrganizationIdAndDepartedAtIsNull(organizationId) <= 1) {
            throw new LastAdminException("Organization", organizationId);
        }
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(ORGANIZATION_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private PermissionResource adminResource(
            Long organizationId, Long userId, Map<String, PermissionAttribute> ownerAttrs) {
        Map<String, PermissionAttribute> attrs = new HashMap<>(ownerAttrs);
        attrs.put("organizationId", PermissionAttribute.stringValue(organizationId.toString()));
        if (userId != null) {
            attrs.put("userId", PermissionAttribute.stringValue(userId.toString()));
        }
        return PermissionResource.builder()
                .kind(ORGANIZATION_ADMIN_RESOURCE_KIND)
                .id(userId == null ? null : userId.toString())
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

    private static Optional<Long> parseLong(String s) {
        try {
            return Optional.of(Long.parseLong(s));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
