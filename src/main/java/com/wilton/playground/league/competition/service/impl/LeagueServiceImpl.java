package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionActionsOnResource;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.SportType;
import com.wilton.playground.common.util.TimeZones;
import com.wilton.playground.core.service.GameCommands;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueVisibility;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.LeagueArchivedEvent;
import com.wilton.playground.league.competition.repository.ArchivePreviewCountsRow;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.OrganizationRepository;
import com.wilton.playground.league.competition.repository.SeasonGameRepository;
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
import com.wilton.playground.league.security.LeaguePrincipalAttributes;
import com.wilton.playground.league.shared.domain.CommunityKind;
import com.wilton.playground.league.shared.domain.MembershipRole;
import com.wilton.playground.league.shared.repository.CommunitySpecifications;
import com.wilton.playground.league.shared.repository.InvitationRepository;
import com.wilton.playground.league.shared.repository.InviteLinkRepository;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import com.wilton.playground.league.shared.service.Communities;
import com.wilton.playground.league.shared.service.CommunityNames;
import com.wilton.playground.league.shared.service.MembershipService;
import com.wilton.playground.notification.service.ChatRoomService;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Window;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.query.EscapeCharacter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
class LeagueServiceImpl implements LeagueService {

    private static final Logger log = LoggerFactory.getLogger(LeagueServiceImpl.class);

    static final String LEAGUE_RESOURCE_KIND = ResourceKinds.LEAGUE;

    private final LeagueRepository leagueRepository;
    private final OrganizationRepository organizationRepository;
    private final MembershipService membershipService;
    private final InvitationRepository invitationRepository;
    private final InviteLinkRepository inviteLinkRepository;
    private final LeaguePermissionContext permissionContext;
    private final ChatRoomService chatRoomService;
    private final ApplicationEventPublisher eventPublisher;
    private final SeasonGameRepository seasonGameRepository;
    private final GameCommands gameCommands;
    private final GameEventPublisher gameEventPublisher;
    private final SeasonRepository seasonRepository;
    private final Communities communities;
    private final OwnerArchiveGate ownerArchiveGate;
    private final EntityManager entityManager;

    @Autowired
    LeagueServiceImpl(
            LeagueRepository leagueRepository,
            OrganizationRepository organizationRepository,
            MembershipService membershipService,
            InvitationRepository invitationRepository,
            InviteLinkRepository inviteLinkRepository,
            LeaguePermissionContext permissionContext,
            ChatRoomService chatRoomService,
            ApplicationEventPublisher eventPublisher,
            SeasonGameRepository seasonGameRepository,
            GameCommands gameCommands,
            GameEventPublisher gameEventPublisher,
            SeasonRepository seasonRepository,
            Communities communities,
            OwnerArchiveGate ownerArchiveGate,
            EntityManager entityManager) {
        this.leagueRepository = leagueRepository;
        this.organizationRepository = organizationRepository;
        this.membershipService = membershipService;
        this.invitationRepository = invitationRepository;
        this.inviteLinkRepository = inviteLinkRepository;
        this.permissionContext = permissionContext;
        this.chatRoomService = chatRoomService;
        this.eventPublisher = eventPublisher;
        this.seasonGameRepository = seasonGameRepository;
        this.gameCommands = gameCommands;
        this.gameEventPublisher = gameEventPublisher;
        this.seasonRepository = seasonRepository;
        this.communities = communities;
        this.ownerArchiveGate = ownerArchiveGate;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional
    public League createLeague(CreateLeagueRequest request, PlaygroundPrincipal principal) {
        Long organizationId = request.organizationId();
        if (organizationId != null
                && organizationRepository.findById(organizationId).isEmpty()) {
            throw new OrganizationNotFoundException(organizationId);
        }
        permissionContext.assertAllowed(principal, newLeagueIn(organizationId), PlaygroundResourceAction.CREATE);

        Optional<League> replayed = findCreatedLeague(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        String name = CommunityNames.stripped(request.name(), League.MAX_NAME_LENGTH);
        String firstSeasonName = CommunityNames.stripped(request.firstSeasonName(), Season.MAX_NAME_LENGTH);
        validateTimezone(request.timezone());
        if (organizationId != null && ownerArchiveGate.lockArchived(organizationId)) {
            throw new OrganizationArchivedException(organizationId);
        }

        League league = new League();
        league.setOrganizationId(organizationId);
        league.setName(name);
        league.setSportType(request.gameDefaults().sportType());
        league.setSportSubtype(request.sportSubtype());
        league.setDescription(request.description());
        league.setVisibility(Objects.requireNonNullElse(request.visibility(), LeagueVisibility.PUBLIC));
        league.setTimezone(request.timezone());
        league.setGameDefaults(request.gameDefaults());
        league.setCreatedByUserId(principal.id());
        league.setRequestId(request.requestId());
        League saved = leagueRepository.saveAndFlush(league);

        Season firstSeason = new Season();
        firstSeason.setLeagueId(saved.getId());
        firstSeason.setName(firstSeasonName);
        firstSeason.setStatus(SeasonStatus.ACTIVE);
        seasonRepository.save(firstSeason);

        chatRoomService.createCommunityChatRoom(saved.getId(), "League " + saved.getId(), principal.id());

        membershipService.join(
                CommunityKind.LEAGUE, saved.getId(), principal.id(), MembershipRole.ADMIN, principal.id());
        log.debug("League {} created under org {}", saved.getId(), saved.getOrganizationId());
        principal.attributes().clear();
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<League> findCreatedLeague(CreateLeagueRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.requestId(), "requestId");
        Optional<League> created = communities.findCreated(League.class, request.requestId(), principal);
        created.ifPresent(league -> {
            requireReadable(league, principal);
            if (!Objects.equals(league.getOrganizationId(), request.organizationId())) {
                throw new WrongStateException();
            }
        });
        return created;
    }

    @Override
    @Transactional
    public League updateLeague(UpdateLeagueRequest request, PlaygroundPrincipal principal) {
        League league = lockedReadableLeague(request.leagueId(), principal);
        permissionContext.assertAllowed(
                principal, permissionContext.leagueResource(league), PlaygroundResourceAction.UPDATE);
        if (league.isArchived()) {
            throw new LeagueArchivedException(league.getId());
        }

        if (request.timezone() != null) {
            validateTimezone(request.timezone());
            league.setTimezone(request.timezone());
        }
        if (request.name() != null) {
            league.setName(CommunityNames.stripped(request.name(), League.MAX_NAME_LENGTH));
        }
        if (request.description() != null) {
            league.setDescription(request.description());
        }
        boolean newVisibility = request.visibility() != null && request.visibility() != league.getVisibility();
        if (newVisibility) {
            league.setVisibility(request.visibility());
        }
        boolean newStatEntryMode =
                request.statEntryMode() != null && request.statEntryMode() != league.getStatEntryMode();
        if (newStatEntryMode) {
            league.setStatEntryMode(request.statEntryMode());
        }
        if (newVisibility || newStatEntryMode) {
            gameEventPublisher.pushAudienceChanged(seasonGameRepository.findGameIdsOfLeague(league.getId()));
        }

        return leagueRepository.save(league);
    }

    @Override
    @Transactional
    public ArchivedLeague archiveLeague(Long leagueId, PlaygroundPrincipal principal) {
        League league = lockedReadableLeague(leagueId, principal);
        permissionContext.assertAllowed(
                principal, permissionContext.leagueResource(league), PlaygroundResourceAction.ARCHIVE);
        if (league.isArchived()) {
            return new ArchivedLeague(league, 0);
        }
        Instant now = Instant.now();
        league.setArchivedAt(now);
        League saved = leagueRepository.saveAndFlush(league);
        invitationRepository.revokeOpen(leagueId, now, principal.id());
        inviteLinkRepository.revokeAll(leagueId, now, principal.id());
        List<Long> cancelled =
                gameCommands.cancelForOwnerArchive(seasonGameRepository.findIdsToCancelAtArchive(leagueId, now), now);
        completeActiveSeasons(leagueId);
        eventPublisher.publishEvent(new LeagueArchivedEvent(saved.getId(), principal.id(), cancelled.size()));
        return new ArchivedLeague(saved, cancelled.size());
    }

    private void completeActiveSeasons(Long leagueId) {
        List<Season> activeSeasons =
                seasonRepository.findWithLockByLeagueIdAndStatusOrderByIdAsc(leagueId, SeasonStatus.ACTIVE);
        for (Season season : activeSeasons) {
            entityManager.refresh(season);
            season.setStatus(SeasonStatus.COMPLETED);
        }
        seasonRepository.saveAll(activeSeasons);
    }

    private League lockedReadableLeague(Long leagueId, PlaygroundPrincipal principal) {
        League league = requireById(leagueId);
        communities.lock(league);
        requireReadable(league, principal);
        return league;
    }

    private void requireReadable(League league, PlaygroundPrincipal principal) {
        permissionContext.requireReadable(
                principal, permissionContext.leagueResource(league), () -> new LeagueNotFoundException(league.getId()));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<League> findReadable(Long leagueId, PlaygroundPrincipal principal) {
        return leagueRepository.findById(leagueId).filter(league -> canRead(league, principal));
    }

    @Override
    @Transactional(readOnly = true)
    public League requireById(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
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

    @Override
    @Transactional(readOnly = true)
    public Set<Long> readableLeagueIds(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (principal == null) {
            return allowedLeagueIds(leagueIds, principal, PlaygroundResourceAction.READ);
        }
        ConcurrentMap<Long, Boolean> memo =
                principal.getAttribute(LeaguePrincipalAttributes.ATTR_READABLE_LEAGUES, ConcurrentHashMap::new);
        Set<Long> misses = new HashSet<>();
        for (Long leagueId : leagueIds) {
            if (!memo.containsKey(leagueId)) {
                misses.add(leagueId);
            }
        }
        if (!misses.isEmpty()) {
            Set<Long> allowed = allowedLeagueIds(misses, principal, PlaygroundResourceAction.READ);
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
    public Map<Long, LeagueArchivePreview> archivePreviews(Set<Long> leagueIds, PlaygroundPrincipal principal) {
        if (principal == null) {
            return Map.of();
        }
        List<League> activeLeagues = leagueRepository.findByIdIn(leagueIds).stream()
                .filter(league -> !league.isArchived())
                .toList();
        Set<Long> allowed = allowedLeagueIds(activeLeagues, principal, PlaygroundResourceAction.ARCHIVE);
        if (allowed.isEmpty()) {
            return Map.of();
        }
        Map<Long, ArchivePreviewCountsRow> countsByLeagueId = new HashMap<>();
        for (ArchivePreviewCountsRow row : seasonGameRepository.countArchivePreview(allowed, Instant.now())) {
            countsByLeagueId.put(row.getLeagueId(), row);
        }
        Map<Long, Integer> activeSeasonsByLeagueId = new HashMap<>();
        for (Season season : seasonRepository.findByLeagueIdInAndStatus(allowed, SeasonStatus.ACTIVE)) {
            activeSeasonsByLeagueId.merge(season.getLeagueId(), 1, Integer::sum);
        }
        Map<Long, LeagueArchivePreview> previews = new HashMap<>();
        for (Long leagueId : allowed) {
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
    public Window<League> searchPublicLeagues(
            String nameContains, SportType sportType, Long organizationId, Scrollable scrollable) {
        Specification<League> spec = (root, query, cb) -> cb.and(
                cb.equal(root.get("kind"), cb.literal(League.KIND)),
                cb.equal(root.get("visibility"), LeagueVisibility.PUBLIC),
                cb.isNull(root.get("archivedAt")));
        if (StringUtils.hasText(nameContains)) {
            String pattern = "%" + EscapeCharacter.DEFAULT.escape(nameContains.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, query, cb) ->
                    cb.like(cb.lower(root.get("name")), pattern, EscapeCharacter.DEFAULT.getEscapeCharacter()));
        }
        if (sportType != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("sportType"), sportType));
        }
        if (organizationId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("organizationId"), organizationId));
        }
        return scroll(spec, scrollable);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<League> findByOrganization(
            Long organizationId, PlaygroundPrincipal principal, Scrollable scrollable) {
        Specification<League> spec = (root, query, cb) ->
                cb.and(cb.equal(root.get("organizationId"), organizationId), cb.isNull(root.get("archivedAt")));
        Set<Long> ownLeagueIds =
                permissionContext.roles(principal).leagueRoles().keySet();
        Specification<League> readable = (root, query, cb) -> cb.equal(root.get("visibility"), LeagueVisibility.PUBLIC);
        if (!ownLeagueIds.isEmpty()) {
            readable = readable.or((root, query, cb) -> root.get("id").in(ownLeagueIds));
        }
        return scroll(spec.and(readable), scrollable);
    }

    private Window<League> scroll(Specification<League> spec, Scrollable scrollable) {
        return leagueRepository.findBy(
                spec,
                query -> query.sortBy(scrollable.sort())
                        .limit(scrollable.limit().max())
                        .scroll(scrollable.position()));
    }

    @Override
    @Transactional(readOnly = true)
    public Window<League> findMyLeagues(PlaygroundPrincipal principal, MembershipRole role, Scrollable scrollable) {
        return scroll(CommunitySpecifications.withMember(principal.id(), role), scrollable);
    }

    private boolean canRead(League league, PlaygroundPrincipal principal) {
        return readableLeagueIds(Set.of(league.getId()), principal).contains(league.getId());
    }

    private static void validateTimezone(String tz) {
        if (!TimeZones.isKnown(tz)) {
            throw new InvalidTimezoneException();
        }
    }

    private static PermissionResource newLeagueIn(Long organizationId) {
        return organizationId == null
                ? PermissionResource.builder().kind(LEAGUE_RESOURCE_KIND).build()
                : LeaguePermissionContext.resourceIn(organizationId, LEAGUE_RESOURCE_KIND, null);
    }
}
