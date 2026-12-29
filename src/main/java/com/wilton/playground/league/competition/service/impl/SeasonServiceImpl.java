package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.domain.Scrollable;
import com.wilton.playground.common.exception.WrongStateException;
import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.common.shared.GameStatus;
import com.wilton.playground.core.domain.Game;
import com.wilton.playground.core.repository.GameRepository;
import com.wilton.playground.core.service.GameEventPublisher;
import com.wilton.playground.core.service.GameService;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.LeagueStatus;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import com.wilton.playground.league.exception.InsufficientLeagueRoleException;
import com.wilton.playground.league.exception.InvalidDateRangeException;
import com.wilton.playground.league.exception.LeagueArchivedException;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.SeasonEndDatePassedException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.shared.domain.OwnerType;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import com.wilton.playground.league.shared.security.OwnerArchiveGate;
import com.wilton.playground.league.shared.security.ResourceKinds;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.ScrollPosition;
import org.springframework.data.domain.Window;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SeasonServiceImpl implements SeasonService {

    private static final Logger log = LoggerFactory.getLogger(SeasonServiceImpl.class);

    static final String SEASON_RESOURCE_KIND = ResourceKinds.SEASON;

    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final GameRepository gameRepository;
    private final GameService gameService;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;
    private final OwnerArchiveGate ownerArchiveGate;
    private final GameEventPublisher gameEventPublisher;
    private final EntityManager entityManager;
    private final Clock clock;

    @Autowired
    SeasonServiceImpl(
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            GameRepository gameRepository,
            GameService gameService,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            OwnerArchiveGate ownerArchiveGate,
            GameEventPublisher gameEventPublisher,
            EntityManager entityManager) {
        this(
                seasonRepository,
                leagueRepository,
                gameRepository,
                gameService,
                permissionContext,
                eventPublisher,
                ownerArchiveGate,
                gameEventPublisher,
                entityManager,
                Clock.systemUTC());
    }

    SeasonServiceImpl(
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            GameRepository gameRepository,
            GameService gameService,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher,
            OwnerArchiveGate ownerArchiveGate,
            GameEventPublisher gameEventPublisher,
            EntityManager entityManager,
            Clock clock) {
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.gameRepository = gameRepository;
        this.gameService = gameService;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
        this.ownerArchiveGate = ownerArchiveGate;
        this.gameEventPublisher = gameEventPublisher;
        this.entityManager = entityManager;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal) {
        League league = requireLeague(request.leagueId());
        assertLeagueAllowed(principal, null, league, PlaygroundResourceAction.CREATE);

        Optional<Season> replayed = findCreatedSeason(request, principal);
        if (replayed.isPresent()) {
            return replayed.get();
        }

        validateDates(request.startDate(), request.endDate());
        ownerArchiveGate.requireNotArchived(OwnerType.LEAGUE, league.getId());

        Season season = new Season();
        season.setLeagueId(league.getId());
        season.setName(request.name());
        season.setStartDate(request.startDate());
        season.setEndDate(request.endDate());
        season.setStatus(SeasonStatus.ACTIVE);
        season.setRequestId(request.requestId());
        Season saved = seasonRepository.saveAndFlush(season);
        log.debug("Season {} created in league {}", saved.getId(), league.getId());
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Season> findCreatedSeason(CreateSeasonRequest request, PlaygroundPrincipal principal) {
        Objects.requireNonNull(request.requestId(), "requestId");
        Optional<Season> created = seasonRepository.findByCreatedByAndRequestId(principal.id(), request.requestId());
        if (created.isPresent() && !created.get().getLeagueId().equals(request.leagueId())) {
            throw new WrongStateException();
        }
        return created;
    }

    private record LockedSeason(Season season, League league, boolean archived) {

        void requireLeagueNotArchived() {
            if (archived) {
                throw new LeagueArchivedException(league.getId());
            }
        }
    }

    private Optional<LockedSeason> lockedSeason(Long seasonId) {
        Optional<Long> leagueId = seasonRepository.findLeagueIdById(seasonId);
        if (leagueId.isEmpty()) {
            return Optional.empty();
        }
        boolean archived = ownerArchiveGate.lockArchived(OwnerType.LEAGUE, leagueId.get());
        Optional<Season> season = seasonRepository.findWithLockById(seasonId);
        season.ifPresent(entityManager::refresh);
        return season.map(locked -> new LockedSeason(locked, requireLeague(leagueId.get()), archived));
    }

    @Override
    @Transactional
    public Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal) {
        LockedSeason locked =
                lockedSeason(request.seasonId()).orElseThrow(() -> new SeasonNotFoundException(request.seasonId()));
        Season season = locked.season();
        assertLeagueAllowed(principal, season.getId(), locked.league(), PlaygroundResourceAction.UPDATE);
        locked.requireLeagueNotArchived();

        validateDates(
                request.startDate() != null ? request.startDate() : season.getStartDate(),
                request.endDate() != null ? request.endDate() : season.getEndDate());

        if (request.name() != null) {
            season.setName(request.name());
        }
        if (request.startDate() != null) {
            season.setStartDate(request.startDate());
        }
        if (request.endDate() != null) {
            season.setEndDate(request.endDate());
        }

        return seasonRepository.save(season);
    }

    @Override
    @Transactional
    public Season setSeasonStatus(Long seasonId, SeasonStatus newStatus, PlaygroundPrincipal principal) {
        LockedSeason locked = lockedSeason(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        Season season = locked.season();
        League league = locked.league();
        assertLeagueAllowed(principal, season.getId(), league, PlaygroundResourceAction.SET_STATUS);
        locked.requireLeagueNotArchived();

        SeasonStatus previous = season.getStatus();
        if (previous == newStatus) {
            return season;
        }
        if (newStatus == SeasonStatus.ACTIVE
                && endDatePassed(season, ZoneId.of(league.getTimezone()), clock.instant())) {
            throw new SeasonEndDatePassedException(season.getId(), season.getEndDate());
        }
        season.setStatus(newStatus);
        Season saved = seasonRepository.save(season);
        eventPublisher.publishEvent(
                new SeasonStatusChangedEvent(saved.getId(), league.getId(), previous, newStatus, principal.id()));
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> findSeasonIdsDueForCompletion(Instant now) {
        LocalDate latestPossibleEndDate = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<Season> candidates =
                seasonRepository.findByStatusAndEndDateBefore(SeasonStatus.ACTIVE, latestPossibleEndDate.plusDays(1));
        if (candidates.isEmpty()) {
            return List.of();
        }
        Map<Long, ZoneId> zoneByLeagueId = new HashMap<>();
        for (League league : leagueRepository.findAllById(
                candidates.stream().map(Season::getLeagueId).collect(Collectors.toSet()))) {
            if (league.getStatus() == LeagueStatus.ARCHIVED) {
                continue;
            }
            try {
                zoneByLeagueId.put(league.getId(), ZoneId.of(league.getTimezone()));
            } catch (DateTimeException e) {
                log.warn(
                        "League {} has an invalid timezone '{}'; its seasons are not auto-completed",
                        league.getId(),
                        league.getTimezone());
            }
        }
        List<Long> due = new ArrayList<>();
        for (Season season : candidates) {
            ZoneId zone = zoneByLeagueId.get(season.getLeagueId());
            if (zone != null && endDatePassed(season, zone, now)) {
                due.add(season.getId());
            }
        }
        return due;
    }

    @Override
    @Transactional
    public boolean autoCompleteSeason(Long seasonId, Instant now) {
        LockedSeason locked = lockedSeason(seasonId).orElse(null);
        if (locked == null || locked.archived() || locked.season().getStatus() != SeasonStatus.ACTIVE) {
            return false;
        }
        Season season = locked.season();
        League league = locked.league();
        if (!endDatePassed(season, ZoneId.of(league.getTimezone()), now)) {
            return false;
        }
        season.setStatus(SeasonStatus.COMPLETED);
        Season saved = seasonRepository.save(season);
        eventPublisher.publishEvent(new SeasonStatusChangedEvent(
                saved.getId(), league.getId(), SeasonStatus.ACTIVE, SeasonStatus.COMPLETED, null));
        log.info("Season {} auto-completed (endDate {})", saved.getId(), saved.getEndDate());
        return true;
    }

    private static boolean endDatePassed(Season season, ZoneId zone, Instant now) {
        return season.getEndDate() != null && season.getEndDate().isBefore(LocalDate.ofInstant(now, zone));
    }

    @Override
    @Transactional
    public void deleteSeason(Long seasonId, PlaygroundPrincipal principal) {
        Long leagueId =
                seasonRepository.findLeagueIdById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
        boolean leagueArchived = ownerArchiveGate.lockArchived(OwnerType.LEAGUE, leagueId);
        seasonRepository.lockAgainstNewGames(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));

        Season season = requireById(seasonId);
        assertLeagueAllowed(principal, seasonId, requireLeague(leagueId), PlaygroundResourceAction.DELETE);
        if (leagueArchived) {
            throw new LeagueArchivedException(leagueId);
        }

        gameRepository
                .findWithLockBySeasonIdOrderByIdAsc(seasonId)
                .forEach(game -> gameEventPublisher.pushGameChanged(game.getId()));
        seasonRepository.delete(season);
    }

    @Override
    @Transactional(readOnly = true)
    public Season requireById(Long seasonId) {
        return seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Season> findInLeague(Long seasonId, Long leagueId) {
        return seasonRepository.findByIdAndLeagueId(seasonId, leagueId);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Season> findByLeaguePaged(Long leagueId, SeasonStatus status, Scrollable scrollable) {
        return status == null
                ? seasonRepository.findByLeagueId(
                        leagueId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : seasonRepository.findByLeagueIdAndStatus(
                        leagueId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public List<Season> findByLeaguesAndStatus(Collection<Long> leagueIds, SeasonStatus status) {
        if (leagueIds.isEmpty()) {
            return List.of();
        }
        return seasonRepository.findByLeagueIdInAndStatus(leagueIds, status);
    }

    @Override
    @Transactional(readOnly = true)
    public Window<Game> findGamesForSeason(
            Long seasonId, Long leagueId, GameStatus status, Scrollable scrollable, PlaygroundPrincipal principal) {
        League league = requireLeague(leagueId);
        if (!permissionContext.isAllowed(
                principal, resource(seasonId, leagueAttrs(league)), PlaygroundResourceAction.READ)) {
            return Window.from(List.of(), _ -> ScrollPosition.keyset(), false);
        }
        return gameService.getGamesOfSeason(seasonId, status, scrollable, principal);
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private void assertLeagueAllowed(
            PlaygroundPrincipal principal, Long seasonId, League league, PlaygroundResourceAction action) {
        try {
            permissionContext.assertAllowed(principal, resource(seasonId, leagueAttrs(league)), action);
        } catch (AccessDeniedException e) {
            throw new InsufficientLeagueRoleException(league.getId(), "LEAGUE_ADMIN");
        }
    }

    private static void validateDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new InvalidDateRangeException("Season", start, end);
        }
    }

    private PermissionResource resource(Long id, Map<String, PermissionAttribute> attrs) {
        return PermissionResource.builder()
                .kind(SEASON_RESOURCE_KIND)
                .id(id == null ? null : id.toString())
                .attributes(attrs)
                .build();
    }

    private Map<String, PermissionAttribute> leagueAttrs(League league) {
        Map<String, PermissionAttribute> attrs = new HashMap<>();
        attrs.put("leagueId", PermissionAttribute.stringValue(league.getId().toString()));
        attrs.put(
                "organizationId",
                PermissionAttribute.stringValue(league.getOrganizationId().toString()));
        attrs.put(
                "leagueVisibility",
                PermissionAttribute.stringValue(league.getVisibility().name()));
        return attrs;
    }
}
