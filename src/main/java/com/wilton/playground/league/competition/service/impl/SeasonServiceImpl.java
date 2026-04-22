package com.wilton.playground.league.competition.service.impl;

import com.wilton.playground.common.security.PlaygroundPrincipal;
import com.wilton.playground.common.security.service.dto.PermissionAttribute;
import com.wilton.playground.common.security.service.dto.PermissionResource;
import com.wilton.playground.common.security.service.dto.PlaygroundResourceAction;
import com.wilton.playground.league.competition.domain.League;
import com.wilton.playground.league.competition.domain.Season;
import com.wilton.playground.league.competition.domain.SeasonStatus;
import com.wilton.playground.league.competition.event.SeasonCreatedEvent;
import com.wilton.playground.league.competition.event.SeasonStatusChangedEvent;
import com.wilton.playground.league.competition.repository.LeagueRepository;
import com.wilton.playground.league.competition.repository.SeasonRepository;
import com.wilton.playground.league.competition.service.SeasonService;
import com.wilton.playground.league.competition.service.dto.CreateSeasonRequest;
import com.wilton.playground.league.competition.service.dto.UpdateSeasonRequest;
import com.wilton.playground.league.exception.LeagueNotFoundException;
import com.wilton.playground.league.exception.SeasonNotFoundException;
import com.wilton.playground.league.exception.StaleWriteException;
import com.wilton.playground.league.shared.security.LeaguePermissionContext;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SeasonServiceImpl implements SeasonService {

    private static final Logger log = LoggerFactory.getLogger(SeasonServiceImpl.class);

    static final String SEASON_RESOURCE_KIND = "season";

    private final SeasonRepository seasonRepository;
    private final LeagueRepository leagueRepository;
    private final LeaguePermissionContext permissionContext;
    private final ApplicationEventPublisher eventPublisher;

    @Autowired
    public SeasonServiceImpl(
            SeasonRepository seasonRepository,
            LeagueRepository leagueRepository,
            LeaguePermissionContext permissionContext,
            ApplicationEventPublisher eventPublisher) {
        this.seasonRepository = seasonRepository;
        this.leagueRepository = leagueRepository;
        this.permissionContext = permissionContext;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public Season createSeason(CreateSeasonRequest request, PlaygroundPrincipal principal) {
        League league = requireLeague(request.leagueId());
        validateDates(request.startDate(), request.endDate());
        permissionContext.assertAllowed(
                principal, resource(null, leagueAttrs(league)), PlaygroundResourceAction.CREATE);

        Season season = new Season();
        season.setLeagueId(league.getId());
        season.setName(request.name());
        season.setStartDate(request.startDate());
        season.setEndDate(request.endDate());
        season.setStatus(SeasonStatus.ACTIVE);
        Season saved = seasonRepository.save(season);
        eventPublisher.publishEvent(new SeasonCreatedEvent(saved.getId(), league.getId(), principal.id()));
        log.debug("Season {} created in league {}", saved.getId(), league.getId());
        return saved;
    }

    @Override
    @Transactional
    public Season updateSeason(UpdateSeasonRequest request, PlaygroundPrincipal principal) {
        Season season = requireById(request.seasonId());
        League league = requireLeague(season.getLeagueId());
        permissionContext.assertAllowed(
                principal, resource(season.getId(), leagueAttrs(league)), PlaygroundResourceAction.UPDATE);

        if (request.expectedVersion() != null && !request.expectedVersion().equals(season.getVersion())) {
            throw new StaleWriteException("Season", season.getId());
        }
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

        try {
            return seasonRepository.save(season);
        } catch (ObjectOptimisticLockingFailureException e) {
            throw new StaleWriteException("Season", season.getId());
        }
    }

    @Override
    @Transactional
    public Season setSeasonStatus(Long seasonId, SeasonStatus newStatus, PlaygroundPrincipal principal) {
        Season season = requireById(seasonId);
        League league = requireLeague(season.getLeagueId());
        permissionContext.assertAllowed(
                principal, resource(season.getId(), leagueAttrs(league)), PlaygroundResourceAction.SET_STATUS);

        SeasonStatus previous = season.getStatus();
        if (previous == newStatus) {
            return season;
        }
        season.setStatus(newStatus);
        Season saved = seasonRepository.save(season);
        eventPublisher.publishEvent(
                new SeasonStatusChangedEvent(saved.getId(), league.getId(), previous, newStatus, principal.id()));
        return saved;
    }

    @Override
    @Transactional
    public void deleteSeason(Long seasonId, PlaygroundPrincipal principal) {
        Season season = requireById(seasonId);
        League league = requireLeague(season.getLeagueId());
        permissionContext.assertAllowed(
                principal, resource(season.getId(), leagueAttrs(league)), PlaygroundResourceAction.DELETE);
        // NOTE: PR 7 will add a SeasonHasReferencedGamesError check once Game.seasonId becomes
        // populated via the schedule service. No games reference seasons yet in PR 5.
        seasonRepository.delete(season);
    }

    @Override
    @Transactional(readOnly = true)
    public Season requireById(Long seasonId) {
        return seasonRepository.findById(seasonId).orElseThrow(() -> new SeasonNotFoundException(seasonId));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Season> findByLeague(Long leagueId, SeasonStatus status) {
        return status == null
                ? seasonRepository.findByLeagueId(leagueId)
                : seasonRepository.findByLeagueIdAndStatus(leagueId, status);
    }

    @Override
    @Transactional(readOnly = true)
    public org.springframework.data.domain.Window<Season> findByLeaguePaged(
            Long leagueId, SeasonStatus status, com.wilton.playground.common.domain.Scrollable scrollable) {
        return status == null
                ? seasonRepository.findByLeagueId(
                        leagueId, scrollable.position(), scrollable.limit(), scrollable.sort())
                : seasonRepository.findByLeagueIdAndStatus(
                        leagueId, status, scrollable.position(), scrollable.limit(), scrollable.sort());
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<Season> findCurrentSeason(Long leagueId) {
        return seasonRepository.findFirstByLeagueIdAndStatusOrderByIdDesc(leagueId, SeasonStatus.ACTIVE);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Season> findByLeaguesAndStatus(java.util.Collection<Long> leagueIds, SeasonStatus status) {
        if (leagueIds.isEmpty()) {
            return List.of();
        }
        return seasonRepository.findByLeagueIdInAndStatus(leagueIds, status);
    }

    private League requireLeague(Long leagueId) {
        return leagueRepository.findById(leagueId).orElseThrow(() -> new LeagueNotFoundException(leagueId));
    }

    private static void validateDates(java.time.LocalDate start, java.time.LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("Season endDate must be on or after startDate");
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
