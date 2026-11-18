package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.SecurityConstants;
import com.wilton.playground.common.security.SecurityUtil;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.core.service.GameLifecycleService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueMembership;
import com.wilton.playground.league.competition.domain.LeagueRole;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Organization;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.event.LeagueCreatedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent;
import com.wilton.playground.league.competition.event.LeagueMembershipChangedEvent.MembershipAdded;
import com.wilton.playground.league.competition.repository.ArchivePreviewCountsRow;
import com.wilton.playground.league.competition.repository.GameResultRepository;
import com.wilton.playground.league.competition.repository.LeagueMembershipRepository;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.LeagueService;
import com.wilton.playground.league.competition.service.dto.ArchivedLeague;
import com.wilton.playground.league.competition.service.dto.CreateLeagueRequest;
import com.wilton.playground.league.competition.service.dto.LeagueArchivePreview;
import com.wilton.playground.league.competition.service.dto.UpdateLeagueRequest;
import com.wilton.playground.league.exception.InvalidTimezoneException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.OrganizationArchivedException;
import com.wilton.playground.league.exception.OrganizationNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.api.LeagueChatRoomLookup;
import com.wilton.playground.league.shared.domain.InvitationStatus;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.SlugGenerationService;
import com.wilton.playground.league.shared.service.dto.GameDefaults;
import com.wilton.playground.notification.domain.LeagueChatRoom;
import com.wilton.playground.notification.service.ChatRoomService;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LeagueServiceImpl implements LeagueService, LeagueChatRoomLookup {

    private static final Logger log = LoggerFactory.getLogger(LeagueServiceImpl.class);

    static final String LEAGUE_RESOURCE_KIND = ResourceKinds.LEAGUE;

    private final LeagueRepository leagueRepository;
    private final OrganizationRepository organizationRepository;
    private final LeagueMembershipRepository membershipRepository;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final SlugGenerationService slugGenerationService;
    private final LeaguePermissionContext permissionContext;
    private final ChatRoomService chatRoomService;
    private final ApplicationEventPublisher eventPublisher;
    private final GameResultRepository gameResultRepository;
    private final GameLifecycleService gameLifecycleService;
    private final SeasonRepository seasonRepository;

    /**
     * Takes the invitation and invite link repositories, not their services: those would create a cycle through
     * {@code InvitationOwnerReadGate}.
     */
    @Autowired
    public LeagueServiceImpl(
            LeagueRepository leagueRepository,
            OrganizationRepository organizationRepository,
            LeagueMembershipRepository membershipRepository,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            SlugGenerationService slugGenerationService,
            LeaguePermissionContext permissionContext,
            ChatRoomService chatRoomService,
            ApplicationEventPublisher eventPublisher,
            GameResultRepository gameResultRepository,
            GameLifecycleService gameLifecycleService,
            SeasonRepository seasonRepository) {
        this.leagueRepository = leagueRepository;
        this.organizationRepository = organizationRepository;
        this.membershipRepository = membershipRepository;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.slugGenerationService = slugGenerationService;
        this.permissionContext = permissionContext;
        this.chatRoomService = chatRoomService;
        this.eventPublisher = eventPublisher;
        this.gameResultRepository = gameResultRepository;
        this.gameLifecycleService = gameLifecycleService;
        this.seasonRepository = seasonRepository;
    }

    @Override
    @Transactional
    public League createLeague(CreateLeagueRequest request, PlaygroundPrincipal principal) {
        Organization organization = organizationRepository
                .findById(request.organizationId())
                .orElseThrow(() -> new OrganizationNotFoundException(request.organizationId()));
        validateTimezone(request.timezone());
        GameDefaults.requireMatching(request.sportType(), request.gameDefaults());

        // Cerbos: only Org admins can create a League.
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(request.organizationId().toString()));
        permissionContext.assertAllowed(principal, resource(null, attrs), PlaygroundResourceAction.CREATE);

        // After the CREATE check so only a caller who may create leagues here learns the Org is archived.
        // Decided from the share-locked row: a concurrent archive waits for this creation, or this sees it.
        if (organizationRepository.lockArchivedForShare(organization.getId()).orElse(false)) {
            throw new OrganizationArchivedException(organization.getId());
        }

        String slug = slugGenerationService.generateSlug(
                request.name(),
                OwnerType.LEAGUE,
                candidate -> !leagueRepository.existsByOrganizationIdAndSlug(request.organizationId(), candidate));

        // Insert League with NULL chat_room_id (nullable in DDL for this two-phase flow —
        // see V1__initial_schema.sql on league.chat_room_id), then provision the chat room
        // and backfill the FK.
        League league = new League();
        league.setOrganizationId(request.organizationId());
        league.setSlug(slug);
        league.setName(request.name());
        league.setSportType(request.sportType());
        league.setSportSubtype(request.sportSubtype());
        league.setDescription(request.description());
        league.setVisibility(request.visibility() != null ? request.visibility() : LeagueVisibility.PUBLIC);
        league.setStatus(LeagueStatus.ACTIVE);
        league.setTimezone(request.timezone());
        league.setGameDefaults(request.gameDefaults());
        league.setCreatedByUserId(principal.id());
        League saved = leagueRepository.save(league);

        LeagueChatRoom chatRoom = chatRoomService.createLeagueChatRoom(saved.getId(), principal.id());
        saved.setChatRoomId(chatRoom.getId());
        saved = leagueRepository.save(saved);

        // Creator becomes the first league admin. createLeagueChatRoom already seeded the
        // matching ChatRoomMember(ADMIN) row; the membership-change listener's add logic is
        // idempotent so republishing here is safe.
        LeagueMembership creatorMembership = new LeagueMembership();
        creatorMembership.setLeagueId(saved.getId());
        creatorMembership.setUserId(principal.id());
        creatorMembership.setRole(LeagueRole.ADMIN);
        creatorMembership.setInvitedById(principal.id());
        creatorMembership.setAcceptedAt(Instant.now());
        membershipRepository.save(creatorMembership);

        eventPublisher.publishEvent(
                new LeagueCreatedEvent(saved.getId(), saved.getOrganizationId(), chatRoom.getId(), principal.id()));
        eventPublisher.publishEvent(new LeagueMembershipChangedEvent(
                saved.getId(),
                List.of(new MembershipAdded(principal.id(), LeagueRole.ADMIN)),
                List.of(),
                List.of(),
                principal.id()));
        log.debug("League {} created under org {}", saved.getId(), saved.getOrganizationId());
        // The creator is now league ADMIN; drop the roles memoised by the CREATE check above.
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional
    public League updateLeague(UpdateLeagueRequest request, PlaygroundPrincipal principal) {
        League league = requireById(request.leagueId());
        permissionContext.requireReadable(
                principal, permissionContext.leagueResource(league), () -> new LeagueNotFoundException(league.getId()));
        permissionContext.assertAllowed(
                principal, permissionContext.leagueResource(league), PlaygroundResourceAction.UPDATE);
        if (league.getStatus() == LeagueStatus.ARCHIVED) {
            throw new LeagueArchivedException(league.getId());
        }

        if (request.expectedVersion() != null && !request.expectedVersion().equals(league.getVersion())) {
            throw new StaleWriteException("League", league.getId());
        }
        if (request.timezone() != null) {
            validateTimezone(request.timezone());
            league.setTimezone(request.timezone());
        }
        if (request.name() != null) {
            league.setName(request.name());
        }
        if (request.description() != null) {
            league.setDescription(request.description());
        }
        if (request.visibility() != null) {
            league.setVisibility(request.visibility());
        }

        try {
            return leagueRepository.save(league);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new StaleWriteException("League", league.getId());
        }
    }

    @Override
    @Transactional
    public ArchivedLeague archiveLeague(Long leagueId, PlaygroundPrincipal principal) {
        League league = requireById(leagueId);
        permissionContext.requireReadable(
                principal, permissionContext.leagueResource(league), () -> new LeagueNotFoundException(leagueId));
        permissionContext.assertAllowed(
                principal, permissionContext.leagueResource(league), PlaygroundResourceAction.ARCHIVE);
        if (league.getStatus() == LeagueStatus.ARCHIVED) {
            return new ArchivedLeague(league, 0);
        }
        league.setStatus(LeagueStatus.ARCHIVED);
        // Flush first: the versioned UPDATE locks the owner row before the revokes touch child rows, and a stale
        // instance fails here with ObjectOptimisticLockingFailureException. The sweep comes after it: games are
        // locked after the owner row, in id order, by core.
        League saved = leagueRepository.saveAndFlush(league);
        Instant now = Instant.now();
        invitationRepository.revokePendingForOwner(
                OwnerType.LEAGUE, leagueId, InvitationStatus.SENT, InvitationStatus.REVOKED, now, principal.id());
        inviteLinkRepository.revokeActiveForOwner(OwnerType.LEAGUE, leagueId, now, principal.id());
        List<Long> cancelled = gameLifecycleService.cancelForOwnerArchive(
                gameResultRepository.findIdsToCancelAtArchive(leagueId, now), now, principal.id());
        completeActiveSeasons(leagueId);
        eventPublisher.publishEvent(new LeagueArchivedEvent(saved.getId(), principal.id(), cancelled.size()));
        return new ArchivedLeague(saved, cancelled.size());
    }

    /**
     * Quietly: members hear once, from the archive notification (PD-3). Loaded after the league flush, so a season
     * the auto-completion job finished first is already COMPLETED here.
     */
    private void completeActiveSeasons(Long leagueId) {
        List<Season> activeSeasons = seasonRepository.findByLeagueIdAndStatus(leagueId, SeasonStatus.ACTIVE);
        for (Season season : activeSeasons) {
            season.setStatus(SeasonStatus.COMPLETED);
        }
        seasonRepository.saveAll(activeSeasons);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<League> resolveByIdOrSlug(String idOrSlug, PlaygroundPrincipal principal) {
        if (idOrSlug == null || idOrSlug.isBlank()) {
            return Optional.empty();
        }
        Optional<League> league = tryResolveById(idOrSlug).or(() -> tryResolveByOrgAndSlug(idOrSlug));
        return league.filter(l -> canRead(l, principal));
    }

    @Override
    @Transactional(readOnly = true)
    public League requireById(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    /** LeagueChatRoomLookup — exported for notification module's sync listener. */
    @Override
    @Transactional(readOnly = true)
    public Long getChatRoomId(long leagueId) {
        return leagueRepository.findById(leagueId).map(League::getChatRoomId).orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public List<League> findAllByIds(Collection<Long> leagueIds) {
        return leagueIds.isEmpty() ? List.of() : leagueRepository.findByIdIn(leagueIds);
    }

    @Override
    @Transactional(readOnly = true)
    public List<League> findReadableByIds(Collection<Long> leagueIds, PlaygroundPrincipal principal) {
        List<League> leagues = findAllByIds(leagueIds);
        Set<Long> readable = readableLeagueIds(new HashSet<>(leagueIds), principal);
        return leagues.stream()
                .filter(league -> readable.contains(league.getId()))
                .toList();
    }

    /**
     * Verdicts are memoised per principal in {@link LeaguePrincipalAttributes#ATTR_READABLE_LEAGUES}, so only ids
     * not yet checked in this request (or subscription event) reach Cerbos. Concurrent callers may both ask for the
     * same miss; the verdict is deterministic, so the duplicate {@code put} is harmless.
     */
    @Override
    @Transactional(readOnly = true)
    public Set<Long> readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        PlaygroundPrincipal checked = principal != null ? principal : SecurityUtil.getAnonymousUser();
        ConcurrentMap<Long, Boolean> memo =
                checked.getAttribute(LeaguePrincipalAttributes.ATTR_READABLE_LEAGUES, ConcurrentHashMap::new);
        Set<Long> misses = new HashSet<>();
        for (Long leagueId : leagueIds) {
            if (!memo.containsKey(leagueId)) {
                misses.add(leagueId);
            }
        }
        if (!misses.isEmpty()) {
            Set<Long> allowed = allowedLeagueIds(misses, checked, PlaygroundResourceAction.READ);
            for (Long leagueId : misses) {
                memo.put(leagueId, allowed.contains(leagueId));
            }
        }
        Set<Long> readable = new HashSet<>();
        for (Long leagueId : leagueIds) {
            if (Boolean.TRUE.equals(memo.get(leagueId))) {
                readable.add(leagueId);
            }
        }
        return readable;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> administrableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return Set.of();
        }
        return allowedLeagueIds(leagueIds, principal, PlaygroundResourceAction.UPDATE);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, LeagueArchivePreview> archivePreviews(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (principal == null || SecurityConstants.ANONYMOUS_USER_ID.equals(principal.id())) {
            return Map.of();
        }
        List<League> activeLeagues = leagueRepository.findByIdIn(leagueIds).stream()
                .filter(league -> league.getStatus() == LeagueStatus.ACTIVE)
                .toList();
        Set<Long> allowed = allowedLeagueIds(activeLeagues, principal, PlaygroundResourceAction.ARCHIVE);
        // Nothing the viewer may archive: nothing to count, so both queries are skipped.
        if (allowed.isEmpty()) {
            return Map.of();
        }
        Map<Long, ArchivePreviewCountsRow> countsByLeagueId = new HashMap<>();
        for (ArchivePreviewCountsRow row : gameResultRepository.countArchivePreview(allowed, Instant.now())) {
            countsByLeagueId.put(row.getLeagueId(), row);
        }
        Map<Long, Integer> activeSeasonsByLeagueId = new HashMap<>();
        for (Season season : seasonRepository.findByLeagueIdInAndStatus(allowed, SeasonStatus.ACTIVE)) {
            activeSeasonsByLeagueId.merge(season.getLeagueId(), 1, Integer::sum);
        }
        Map<Long, LeagueArchivePreview> previews = new HashMap<>();
        for (Long leagueId : allowed) {
            // A league with no games has no count row.
            ArchivePreviewCountsRow counts = countsByLeagueId.get(leagueId);
            int activeSeasons = activeSeasonsByLeagueId.getOrDefault(leagueId, 0);
            previews.put(
                    leagueId,
                    counts == null
                            ? new LeagueArchivePreview(0, 0, 0, activeSeasons)
                            : new LeagueArchivePreview(
                                    Math.toIntExact(counts.getGamesToCancel()),
                                    Math.toIntExact(counts.getUnconfirmedResults()),
                                    Math.toIntExact(counts.getUnreportedPastGames()),
                                    activeSeasons));
        }
        return previews;
    }

    private Set<Long> allowedLeagueIds(
            Set<Long> leagueIds, PlaygroundPrincipal principal, PlaygroundResourceAction action) {
        if (leagueIds.isEmpty()) {
            return Set.of();
        }
        return allowedLeagueIds(leagueRepository.findByIdIn(leagueIds), principal, action);
    }

    /** For leagues the caller has already loaded, so they are not loaded twice. */
    private Set<Long> allowedLeagueIds(
            List<League> leagues, PlaygroundPrincipal principal, PlaygroundResourceAction action) {
        List<PermissionActionsOnResource> requests = new ArrayList<>();
        Map<PermissionResource, Long> idByResource = new IdentityHashMap<>();
        for (League league : leagues) {
            PermissionResource resource = permissionContext.leagueResource(league);
            requests.add(new PermissionActionsOnResource(resource, action));
            idByResource.put(resource, league.getId());
        }
        Set<Long> allowed = new HashSet<>();
        permissionContext.isAllowedMany(principal, requests).forEach((resource, byAction) -> {
            Long leagueId = idByResource.get(resource);
            if (leagueId != null && Boolean.TRUE.equals(byAction.get(action))) {
                allowed.add(leagueId);
            }
        });
        return allowed;
    }

    @Override
    @Transactional(readOnly = true)
    public Window<League> searchPublicLeagues(String nameContains, SportType sportType, Scrollable scrollable) {
        if (nameContains != null && !nameContains.isBlank()) {
            return leagueRepository.findByVisibilityAndStatusAndNameContainingIgnoreCase(
                    LeagueVisibility.PUBLIC,
                    LeagueStatus.ACTIVE,
                    nameContains,
                    scrollable.position(),
                    scrollable.limit(),
                    scrollable.sort());
        }
        if (sportType != null) {
            return leagueRepository.findByVisibilityAndStatusAndSportType(
                    LeagueVisibility.PUBLIC,
                    LeagueStatus.ACTIVE,
                    sportType,
                    scrollable.position(),
                    scrollable.limit(),
                    scrollable.sort());
        }
        return leagueRepository.findByVisibilityAndStatus(
                LeagueVisibility.PUBLIC,
                LeagueStatus.ACTIVE,
                scrollable.position(),
                scrollable.limit(),
                scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public Window<League> findByOrganization(
            Long organizationId, PlaygroundPrincipal principal, Scrollable scrollable) {
        // league.yaml's read rule (PUBLIC, member, or org admin) expressed in SQL over the same
        // memoised principal attributes Cerbos receives. Not a Cerbos post-filter: dropping rows
        // from a keyset page can leave it without an end cursor, and the derived-role expressions
        // aren't translatable by JpaQueryPlanAdapter.
        Specification<League> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("organizationId"), organizationId),
                cb.equal(root.get("status"), LeagueStatus.ACTIVE));
        if (!permissionContext.orgAdminIds(principal).contains(organizationId)) {
            Set<Long> memberLeagueIds = permissionContext.leagueRoles(principal).keySet();
            Specification<League> readable =
                    (root, query, cb) -> cb.equal(root.get("visibility"), LeagueVisibility.PUBLIC);
            if (!memberLeagueIds.isEmpty()) {
                readable = readable.or((root, query, cb) -> root.get("id").in(memberLeagueIds));
            }
            spec = spec.and(readable);
        }
        return leagueRepository.findBy(
                spec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<League> findMyLeagues(PlaygroundPrincipal principal, LeagueRole role, Scrollable scrollable) {
        List<LeagueMembership> memberships = role == null
                ? membershipRepository.findByUserIdAndDepartedAtIsNull(principal.id())
                : membershipRepository
                        .findByUserIdAndRoleAndDepartedAtIsNull(
                                principal.id(), role, ScrollPosition.keyset(), scrollable.limit(), scrollable.sort())
                        .stream()
                        .toList();
        if (memberships.isEmpty()) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        List<Long> leagueIds =
                memberships.stream().map(LeagueMembership::getLeagueId).toList();
        List<League> leagues = leagueRepository.findByIdIn(leagueIds).stream()
                .sorted((a, b) -> Long.compare(b.getId(), a.getId()))
                .toList();
        return Window.from(leagues, _ -> ScrollPosition.keyset(), false);
    }

    private Optional<League> tryResolveById(String idOrSlug) {
        try {
            return leagueRepository.findById(Long.parseLong(idOrSlug));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    /** Slug form: {@code orgSlug/leagueSlug}. */
    private Optional<League> tryResolveByOrgAndSlug(String idOrSlug) {
        int idx = idOrSlug.indexOf('/');
        if (idx <= 0 || idx == idOrSlug.length() - 1) {
            return Optional.empty();
        }
        String orgSlug = idOrSlug.substring(0, idx);
        String leagueSlug = idOrSlug.substring(idx + 1);
        return organizationRepository
                .findBySlug(orgSlug)
                .flatMap(org -> leagueRepository.findByOrganizationIdAndSlug(org.getId(), leagueSlug));
    }

    private boolean canRead(League league, PlaygroundPrincipal principal) {
        return readableLeagueIds(Set.of(league.getId()), principal).contains(league.getId());
    }

    private static void validateTimezone(String tz) {
        if (tz == null || tz.isBlank()) {
            throw new InvalidTimezoneException(tz);
        }
        try {
            ZoneId.of(tz);
        } catch (DateTimeException e) {
            throw new InvalidTimezoneException(tz);
        }
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(LEAGUE_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }
}
